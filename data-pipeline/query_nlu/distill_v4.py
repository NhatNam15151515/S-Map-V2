"""Train Student QueryNluV4Model (6L x d192 Pre-LN SwiGLU + CRF) via ViSoBERT/PhoBERT KD + EMA."""

import argparse
import json
import math
import random
import sys
import time
from pathlib import Path

import numpy as np
import torch
import torch.nn as nn
import torch.nn.functional as F
from torch.utils.data import DataLoader, Dataset, Sampler

if __package__ is None or __package__ == "":
    sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from query_nlu.model import QueryNluV4Model
from query_nlu.normalizer import compute_word_feature_bits, normalize_query_rich
from query_nlu.postprocess import extract_entities, repair_bio_sequence, viterbi_decode
from query_nlu.schema import (
    CATEGORIES,
    CATEGORY_TO_ID,
    DEFAULT_MAX_SEQ_LEN,
    DEFAULT_MAX_WORDS,
    INTENTS,
    INTENT_TO_ID,
    PAD_ID,
    SLOT_LABELS,
    SLOT_TO_ID,
)
from query_nlu.wordpiece import WordPieceTokenizer, train_wordpiece_vocab


def set_seed(seed: int) -> None:
    random.seed(seed)
    np.random.seed(seed)
    torch.manual_seed(seed)
    if torch.cuda.is_available():
        torch.cuda.manual_seed_all(seed)


def load_jsonl(path: Path, max_samples: int = 0) -> list[dict]:
    items: list[dict] = []
    with path.open(encoding="utf-8") as fh:
        for line in fh:
            line = line.strip()
            if not line:
                continue
            items.append(json.loads(line))
            if 0 < max_samples <= len(items):
                break
    return items


class LengthBucketBatchSampler(Sampler[list[int]]):
    def __init__(
        self,
        lengths: list[int],
        batch_size: int,
        shuffle: bool = True,
        mega_mult: int = 32,
        seed: int = 0,
    ) -> None:
        self.lengths = lengths
        self.batch_size = batch_size
        self.shuffle = shuffle
        self.mega_mult = mega_mult
        self.seed = seed
        self._epoch = 0

    def __iter__(self):
        n = len(self.lengths)
        if self.shuffle:
            rng = random.Random(self.seed + self._epoch)
            self._epoch += 1
            indices = list(range(n))
            rng.shuffle(indices)
            mega_size = self.batch_size * self.mega_mult
            batches: list[list[int]] = []
            for start in range(0, n, mega_size):
                chunk = indices[start : start + mega_size]
                chunk.sort(key=self.lengths.__getitem__)
                for b_start in range(0, len(chunk), self.batch_size):
                    batches.append(chunk[b_start : b_start + self.batch_size])
            rng.shuffle(batches)
        else:
            sorted_idx = sorted(range(n), key=self.lengths.__getitem__)
            batches = [sorted_idx[i : i + self.batch_size] for i in range(0, n, self.batch_size)]
        for batch in batches:
            yield batch

    def __len__(self) -> int:
        return (len(self.lengths) + self.batch_size - 1) // self.batch_size


class ModelEMA:
    def __init__(self, model: nn.Module, decay: float = 0.999) -> None:
        self.decay = decay
        self.shadow: dict[str, torch.Tensor] = {
            k: v.detach().clone() for k, v in model.state_dict().items()
        }

    @torch.no_grad()
    def update(self, model: nn.Module) -> None:
        for k, v in model.state_dict().items():
            if v.is_floating_point():
                self.shadow[k].mul_(self.decay).add_(v.detach(), alpha=1.0 - self.decay)
            else:
                self.shadow[k].copy_(v.detach())

    def apply_to(self, model: nn.Module) -> dict[str, torch.Tensor]:
        backup = {k: v.detach().clone() for k, v in model.state_dict().items()}
        model.load_state_dict(self.shadow, strict=True)
        return backup

    def restore(self, model: nn.Module, backup: dict[str, torch.Tensor]) -> None:
        model.load_state_dict(backup, strict=True)


class QueryNluV4Dataset(Dataset):
    def __init__(
        self,
        records: list[dict],
        tokenizer: WordPieceTokenizer,
        max_seq_len: int = DEFAULT_MAX_SEQ_LEN,
    ) -> None:
        self.samples: list[tuple[list[int], list[int], list[int], list[int], list[int], int, int, float, int]] = []
        self.lengths: list[int] = []
        for idx, rec in enumerate(records):
            if "display_words" in rec and "comma_before" in rec:
                a_words = rec["words"]
                d_words = rec["display_words"]
                c_before = rec["comma_before"]
            else:
                a_words, d_words, c_before = normalize_query_rich(rec["raw"], max_words=DEFAULT_MAX_WORDS)
            feat_bits = compute_word_feature_bits(a_words, d_words, c_before)
            ids, mask, word_ids, feat_ids = tokenizer.encode_words_with_features(
                d_words, feat_bits, max_seq_len=max_seq_len, pad_to_max=False
            )
            word_first_pos: list[int] = []
            slot_ids: list[int] = []
            seen: set[int] = set()
            slots_raw = rec["slots"]
            for pos, w_idx in enumerate(word_ids):
                if 0 <= w_idx < len(slots_raw) and w_idx not in seen and len(word_first_pos) < DEFAULT_MAX_WORDS:
                    seen.add(w_idx)
                    word_first_pos.append(pos)
                    slot_ids.append(SLOT_TO_ID[slots_raw[w_idx]])
            self.samples.append((
                ids,
                mask,
                feat_ids,
                word_first_pos,
                slot_ids,
                INTENT_TO_ID[rec["intent"]],
                CATEGORY_TO_ID[rec["category"]],
                float(rec["near_me"]),
                idx,
            ))
            self.lengths.append(len(ids))
        self.raw_records = records

    def __len__(self) -> int:
        return len(self.samples)

    def __getitem__(self, idx: int):
        return self.samples[idx]


def collate_v4(batch):
    max_seq = max(len(item[0]) for item in batch)
    max_words = max(1, max(len(item[3]) for item in batch))
    bsz = len(batch)

    input_ids = torch.full((bsz, max_seq), PAD_ID, dtype=torch.long)
    attention_mask = torch.zeros((bsz, max_seq), dtype=torch.long)
    feat_ids = torch.zeros((bsz, max_seq), dtype=torch.long)
    word_first_pos = torch.zeros((bsz, max_words), dtype=torch.long)
    word_slots = torch.zeros((bsz, max_words), dtype=torch.long)
    word_mask = torch.zeros((bsz, max_words), dtype=torch.bool)
    intents = torch.zeros(bsz, dtype=torch.long)
    cats = torch.zeros(bsz, dtype=torch.long)
    near_me = torch.zeros(bsz, dtype=torch.float32)
    row_indices = torch.zeros(bsz, dtype=torch.long)

    for i, (ids, msk, f_ids, w_pos, s_ids, intent, cat, nm, r_idx) in enumerate(batch):
        s_len = len(ids)
        w_len = len(w_pos)
        input_ids[i, :s_len] = torch.tensor(ids, dtype=torch.long)
        attention_mask[i, :s_len] = torch.tensor(msk, dtype=torch.long)
        feat_ids[i, :s_len] = torch.tensor(f_ids, dtype=torch.long)
        if w_len > 0:
            word_first_pos[i, :w_len] = torch.tensor(w_pos, dtype=torch.long)
            word_slots[i, :w_len] = torch.tensor(s_ids, dtype=torch.long)
            word_mask[i, :w_len] = True
        intents[i] = intent
        cats[i] = cat
        near_me[i] = nm
        row_indices[i] = r_idx
    return input_ids, attention_mask, feat_ids, word_first_pos, word_slots, word_mask, intents, cats, near_me, row_indices


def kd_kl_loss(student_logits: torch.Tensor, teacher_logits: torch.Tensor, temperature: float) -> torch.Tensor:
    s_f = student_logits.float() / temperature
    t_f = teacher_logits.float() / temperature
    return F.kl_div(F.log_softmax(s_f, dim=-1), F.softmax(t_f, dim=-1), reduction="batchmean") * (temperature ** 2)


def masked_slot_kl_loss(
    student_word_logits: torch.Tensor,
    teacher_word_logits: torch.Tensor,
    word_mask: torch.Tensor,
    temperature: float,
) -> torch.Tensor:
    s_log_p = F.log_softmax(student_word_logits.float() / temperature, dim=-1)
    t_p = F.softmax(teacher_word_logits.float() / temperature, dim=-1)
    per_tok = F.kl_div(s_log_p, t_p, reduction="none").sum(dim=-1)
    mask_f = word_mask.float()
    return (per_tok * mask_f).sum() / mask_f.sum().clamp(min=1.0) * (temperature ** 2)


@torch.no_grad()
def evaluate_v4(model: QueryNluV4Model, loader: DataLoader, raw_records: list[dict], device: torch.device) -> dict:
    model.eval()
    crf_params = model.crf.export_params()
    intent_ok = cat_ok = near_tp = near_fp = near_fn = 0
    tok_ok = tok_total = span_tp = span_fp = span_fn = exact_frames = 0
    total = 0
    use_amp = device.type == "cuda"

    for inp, msk, f_ids, w_pos, _w_slots, w_mask, intents, cats, near_me, r_indices in loader:
        bsz = inp.shape[0]
        inp = inp.to(device, non_blocking=True)
        msk = msk.to(device, non_blocking=True)
        f_ids = f_ids.to(device, non_blocking=True)
        w_pos = w_pos.to(device, non_blocking=True)
        with torch.amp.autocast("cuda", dtype=torch.float16, enabled=use_amp):
            i_log, c_log, n_log, s_log = model(inp, msk, f_ids)
        gather_idx = w_pos.unsqueeze(-1).expand(-1, -1, s_log.shape[-1])
        w_emit = torch.gather(s_log.float(), dim=1, index=gather_idx).cpu().tolist()

        i_preds = i_log.float().argmax(dim=-1).cpu().tolist()
        c_preds = c_log.float().argmax(dim=-1).cpu().tolist()
        n_preds = (torch.sigmoid(n_log.float()) >= 0.5).long().cpu().tolist()
        w_lens = w_mask.long().sum(dim=1).tolist()
        i_gold = intents.tolist()
        c_gold = cats.tolist()
        n_gold_list = [int(round(x)) for x in near_me.tolist()]
        orig_list = r_indices.tolist()

        for b in range(bsz):
            rec = raw_records[orig_list[b]]
            total += 1
            words = rec["words"]
            w_len = min(len(words), w_lens[b])
            gold_slots = rec["slots"][:len(words)]
            if w_len > 0:
                pred_ids = viterbi_decode(
                    w_emit[b][:w_len],
                    crf_params["transitions"],
                    crf_params["start_transitions"],
                    crf_params["end_transitions"],
                )
                pred_slots = [SLOT_LABELS[t] for t in pred_ids]
                if len(pred_slots) < len(words):
                    pred_slots.extend(["O"] * (len(words) - len(pred_slots)))
                pred_slots = repair_bio_sequence(pred_slots)
            else:
                pred_slots = ["O"] * len(words)

            i_ok = i_preds[b] == i_gold[b]
            c_ok = c_preds[b] == c_gold[b]
            n_pred = n_preds[b]
            n_gold = n_gold_list[b]
            intent_ok += int(i_ok)
            cat_ok += int(c_ok)
            if n_pred == 1 and n_gold == 1:
                near_tp += 1
            elif n_pred == 1 and n_gold == 0:
                near_fp += 1
            elif n_pred == 0 and n_gold == 1:
                near_fn += 1

            for p_lbl, g_lbl in zip(pred_slots, gold_slots):
                tok_total += 1
                tok_ok += int(p_lbl == g_lbl)

            pred_spans = set(extract_entities(words, pred_slots))
            gold_spans = set(extract_entities(words, gold_slots))
            span_tp += len(pred_spans & gold_spans)
            span_fp += len(pred_spans - gold_spans)
            span_fn += len(gold_spans - pred_spans)
            if i_ok and c_ok and (n_pred == n_gold) and pred_spans == gold_spans:
                exact_frames += 1

    near_f1 = (2 * near_tp) / max(1, 2 * near_tp + near_fp + near_fn)
    slot_f1 = (2 * span_tp) / max(1, 2 * span_tp + span_fp + span_fn)
    return {
        "samples": total,
        "intent_acc": round(intent_ok / max(1, total), 4),
        "category_acc": round(cat_ok / max(1, total), 4),
        "near_me_f1": round(near_f1, 4),
        "slot_token_acc": round(tok_ok / max(1, tok_total), 4),
        "slot_span_f1": round(slot_f1, 4),
        "exact_frame_acc": round(exact_frames / max(1, total), 4),
    }


def _score_metrics(metrics: dict) -> float:
    return 0.30 * metrics["intent_acc"] + 0.15 * metrics["category_acc"] + 0.55 * metrics["slot_span_f1"]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--data-dir", type=Path, default=Path("data-pipeline/output/query_nlu_v4"))
    parser.add_argument("--train-file", default="train.jsonl")
    parser.add_argument("--kd-prefix-rows", type=int, default=0)
    parser.add_argument("--teacher-logits", type=Path, default=None)
    parser.add_argument("--init-crf-from", type=Path, default=None)
    parser.add_argument("--resume-from", type=Path, default=None)
    parser.add_argument("--gold-eval", type=Path, default=Path(__file__).resolve().parent / "gold_eval.json")
    parser.add_argument("--epochs", type=int, default=14)
    parser.add_argument("--batch-size", type=int, default=512)
    parser.add_argument("--lr", type=float, default=2.5e-3)
    parser.add_argument("--vocab-size", type=int, default=12288)
    parser.add_argument("--max-seq-len", type=int, default=DEFAULT_MAX_SEQ_LEN)
    parser.add_argument("--d-model", type=int, default=192)
    parser.add_argument("--n-heads", type=int, default=6)
    parser.add_argument("--n-layers", type=int, default=6)
    parser.add_argument("--d-ff", type=int, default=384)
    parser.add_argument("--dropout", type=float, default=0.1)
    parser.add_argument("--ema-decay", type=float, default=0.999)
    parser.add_argument("--temperature", type=float, default=2.0)
    parser.add_argument("--alpha", type=float, default=0.6)
    parser.add_argument("--slot-loss-weight", type=float, default=2.5)
    parser.add_argument("--label-smoothing", type=float, default=0.02)
    parser.add_argument("--max-train-samples", type=int, default=0)
    parser.add_argument("--max-val-samples", type=int, default=0)
    parser.add_argument("--seed", type=int, default=202515)
    parser.add_argument("--device", default="auto")
    parser.add_argument("--force-regen", action="store_true")
    parser.add_argument("--eval-test", action="store_true")
    args = parser.parse_args()

    set_seed(args.seed)
    out = args.data_dir
    out.mkdir(parents=True, exist_ok=True)
    device = torch.device("cuda" if torch.cuda.is_available() else "cpu") if args.device == "auto" else torch.device(args.device)

    train_records = load_jsonl(out / args.train_file, args.max_train_samples)
    val_records = load_jsonl(out / "val.jsonl", args.max_val_samples)
    test_records = load_jsonl(out / "test.jsonl", 0) if args.eval_test and (out / "test.jsonl").is_file() else []
    gold_records = json.loads(args.gold_eval.read_text(encoding="utf-8")) if args.gold_eval.is_file() else []

    vocab_path = out / "vocab_v4.txt"
    if args.force_regen or not vocab_path.is_file():
        print(f"Training accent-aware WordPiece vocab_v4 (size={args.vocab_size})...", flush=True)
        vocab_corpus_recs = load_jsonl(out / "train.jsonl", 0)
        vocab_count = train_wordpiece_vocab(
            (" ".join(r.get("display_words") or r["words"]) for r in vocab_corpus_recs),
            vocab_path,
            vocab_size=args.vocab_size,
        )
        print(f"Vocab saved: {vocab_count} tokens -> {vocab_path}", flush=True)

    teacher_data = None
    use_kd = args.teacher_logits is not None and args.teacher_logits.is_file() and args.alpha > 0.0
    kd_limit = args.kd_prefix_rows if args.kd_prefix_rows > 0 else len(train_records)
    if use_kd:
        teacher_data = torch.load(args.teacher_logits, map_location="cpu", weights_only=True)
        if int(teacher_data["num_samples"]) < kd_limit:
            raise ValueError(
                f"teacher_logits has {teacher_data['num_samples']} rows, need >= {kd_limit}"
            )
        print(
            f"KD enabled: teacher={teacher_data.get('model_name')} T={args.temperature} "
            f"alpha={args.alpha} kd_prefix={kd_limit}/{len(train_records)}",
            flush=True,
        )
    else:
        print("KD disabled (pure supervised v4)", flush=True)

    tokenizer = WordPieceTokenizer.from_file(vocab_path)
    train_ds = QueryNluV4Dataset(train_records, tokenizer, args.max_seq_len)
    val_ds = QueryNluV4Dataset(val_records, tokenizer, args.max_seq_len)
    test_ds = QueryNluV4Dataset(test_records, tokenizer, args.max_seq_len) if test_records else None
    gold_ds = QueryNluV4Dataset(gold_records, tokenizer, args.max_seq_len) if gold_records else None

    pin = device.type == "cuda"
    train_sampler = LengthBucketBatchSampler(train_ds.lengths, args.batch_size, shuffle=True, seed=args.seed)
    val_sampler = LengthBucketBatchSampler(val_ds.lengths, max(512, args.batch_size), shuffle=False)
    train_loader = DataLoader(train_ds, batch_sampler=train_sampler, collate_fn=collate_v4, pin_memory=pin)
    val_loader = DataLoader(val_ds, batch_sampler=val_sampler, collate_fn=collate_v4, pin_memory=pin)
    test_loader = (
        DataLoader(
            test_ds,
            batch_sampler=LengthBucketBatchSampler(test_ds.lengths, max(512, args.batch_size), shuffle=False),
            collate_fn=collate_v4,
            pin_memory=pin,
        )
        if test_ds
        else None
    )
    gold_loader = DataLoader(gold_ds, batch_size=69, shuffle=False, collate_fn=collate_v4, pin_memory=pin) if gold_ds else None

    if device.type == "cuda":
        torch.cuda.reset_peak_memory_stats()

    model = QueryNluV4Model(
        vocab_size=tokenizer.vocab_size,
        max_seq_len=args.max_seq_len,
        d_model=args.d_model,
        n_heads=args.n_heads,
        n_layers=args.n_layers,
        d_ff=args.d_ff,
        num_intents=len(INTENTS),
        num_categories=len(CATEGORIES),
        num_slots=len(SLOT_LABELS),
        dropout=args.dropout,
    ).to(device)
    print(f"Student v4 params: {model.count_parameters():,} device={device} dropout={args.dropout} ema={args.ema_decay}", flush=True)

    if args.resume_from is not None and args.resume_from.is_file():
        res_ckpt = torch.load(args.resume_from, map_location=device, weights_only=True)
        model.load_state_dict(res_ckpt["state_dict"], strict=True)
        print(f"Resumed Student v4 from {args.resume_from} (prev val={res_ckpt.get('val')})", flush=True)
    elif args.init_crf_from is not None and args.init_crf_from.is_file():
        t_ckpt = torch.load(args.init_crf_from, map_location="cpu", weights_only=True)
        with torch.no_grad():
            sd = t_ckpt.get("state_dict", {})
            if "crf.transitions" in sd:
                model.crf.transitions.copy_(sd["crf.transitions"].to(device))
                model.crf.start_transitions.copy_(sd["crf.start_transitions"].to(device))
                model.crf.end_transitions.copy_(sd["crf.end_transitions"].to(device))
                print(f"Initialized CRF transitions from {args.init_crf_from}", flush=True)
            elif "crf" in t_ckpt:
                c = t_ckpt["crf"]
                model.crf.transitions.copy_(torch.tensor(c["transitions"], dtype=torch.float32, device=device))
                model.crf.start_transitions.copy_(torch.tensor(c["start_transitions"], dtype=torch.float32, device=device))
                model.crf.end_transitions.copy_(torch.tensor(c["end_transitions"], dtype=torch.float32, device=device))
                print(f"Initialized CRF dict from {args.init_crf_from}", flush=True)

    ema = ModelEMA(model, decay=args.ema_decay) if args.ema_decay > 0.0 else None
    optimizer = torch.optim.AdamW(model.parameters(), lr=args.lr, weight_decay=0.01)
    total_steps = max(1, len(train_loader) * args.epochs)
    warmup_steps = max(1, int(total_steps * 0.08))

    def lr_lambda(step: int) -> float:
        if step < warmup_steps:
            return float(step + 1) / float(warmup_steps)
        progress = float(step - warmup_steps) / float(max(1, total_steps - warmup_steps))
        return max(0.05, 0.5 * (1.0 + math.cos(math.pi * progress)))

    scheduler = torch.optim.lr_scheduler.LambdaLR(optimizer, lr_lambda)
    use_amp = device.type == "cuda"
    scaler = torch.amp.GradScaler("cuda", enabled=use_amp)
    ce_intent = nn.CrossEntropyLoss(label_smoothing=args.label_smoothing)
    ce_cat = nn.CrossEntropyLoss(label_smoothing=args.label_smoothing)
    alpha = args.alpha if use_kd else 0.0
    temp = args.temperature

    best_score = -1.0
    history: list[dict] = []
    ckpt_path = out / "best.pt"
    train_start = time.perf_counter()

    for epoch in range(1, args.epochs + 1):
        model.train()
        ep_start = time.perf_counter()
        loss_sum = 0.0
        for inp, msk, f_ids, w_pos, w_slots, w_mask, intents, cats, near_me, r_idx in train_loader:
            inp = inp.to(device, non_blocking=True)
            msk = msk.to(device, non_blocking=True)
            f_ids = f_ids.to(device, non_blocking=True)
            w_pos = w_pos.to(device, non_blocking=True)
            w_slots = w_slots.to(device, non_blocking=True)
            w_mask = w_mask.to(device, non_blocking=True)
            intents = intents.to(device, non_blocking=True)
            cats = cats.to(device, non_blocking=True)
            near_me = near_me.to(device, non_blocking=True)

            optimizer.zero_grad(set_to_none=True)
            with torch.amp.autocast("cuda", dtype=torch.float16, enabled=use_amp):
                i_log, c_log, n_log, s_log = model(inp, msk, f_ids)
                gather_idx = w_pos.unsqueeze(-1).expand(-1, -1, len(SLOT_LABELS))
                s_word = torch.gather(s_log, dim=1, index=gather_idx)

                hard_i = ce_intent(i_log.float(), intents)
                hard_c = ce_cat(c_log.float(), cats)
                hard_n = F.binary_cross_entropy_with_logits(n_log.float(), near_me.float())
                hard_s = model.crf.neg_log_likelihood(s_word, w_slots, w_mask)

                if use_kd:
                    assert teacher_data is not None
                    w_max = s_word.shape[1]
                    if kd_limit < len(train_records):
                        kd_sel = r_idx < kd_limit
                        if kd_sel.any():
                            kd_r = r_idx[kd_sel]
                            kd_dev = kd_sel.to(device, non_blocking=True)
                            t_i = teacher_data["intent_logits"][kd_r].to(device, non_blocking=True)
                            t_c = teacher_data["category_logits"][kd_r].to(device, non_blocking=True)
                            t_n = teacher_data["near_me_logit"][kd_r].to(device, non_blocking=True)
                            t_s = teacher_data["slot_logits"][kd_r, :w_max, :].to(device, non_blocking=True)
                            eff_alpha = alpha * float(kd_sel.float().mean().item())
                            l_intent = (1.0 - eff_alpha) * hard_i + eff_alpha * kd_kl_loss(i_log[kd_dev], t_i, temp)
                            l_cat = (1.0 - eff_alpha) * hard_c + eff_alpha * kd_kl_loss(c_log[kd_dev], t_c, temp)
                            l_near = (1.0 - eff_alpha) * hard_n + eff_alpha * F.binary_cross_entropy_with_logits(
                                n_log[kd_dev].float(), torch.sigmoid(t_n.float())
                            )
                            l_slot = (1.0 - eff_alpha) * hard_s + eff_alpha * masked_slot_kl_loss(
                                s_word[kd_dev], t_s, w_mask[kd_dev], temp
                            )
                        else:
                            l_intent, l_cat, l_near, l_slot = hard_i, hard_c, hard_n, hard_s
                    else:
                        t_i = teacher_data["intent_logits"][r_idx].to(device, non_blocking=True)
                        t_c = teacher_data["category_logits"][r_idx].to(device, non_blocking=True)
                        t_n = teacher_data["near_me_logit"][r_idx].to(device, non_blocking=True)
                        t_s = teacher_data["slot_logits"][r_idx, :w_max, :].to(device, non_blocking=True)

                        l_intent = (1.0 - alpha) * hard_i + alpha * kd_kl_loss(i_log, t_i, temp)
                        l_cat = (1.0 - alpha) * hard_c + alpha * kd_kl_loss(c_log, t_c, temp)
                        l_near = (1.0 - alpha) * hard_n + alpha * F.binary_cross_entropy_with_logits(
                            n_log.float(), torch.sigmoid(t_n.float())
                        )
                        l_slot = (1.0 - alpha) * hard_s + alpha * masked_slot_kl_loss(s_word, t_s, w_mask, temp)
                else:
                    l_intent, l_cat, l_near, l_slot = hard_i, hard_c, hard_n, hard_s

                loss = l_intent + l_cat + 0.5 * l_near + args.slot_loss_weight * l_slot

            scaler.scale(loss).backward()
            scaler.unscale_(optimizer)
            torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0)
            scaler.step(optimizer)
            scaler.update()
            scheduler.step()
            if ema is not None:
                ema.update(model)
            loss_sum += float(loss.item())

        raw_val = evaluate_v4(model, val_loader, val_records, device)
        raw_score = _score_metrics(raw_val)
        chosen_kind = "raw"
        chosen_val = raw_val
        chosen_score = raw_score
        ema_val = None

        if ema is not None:
            backup = ema.apply_to(model)
            ema_val = evaluate_v4(model, val_loader, val_records, device)
            ema_score = _score_metrics(ema_val)
            if ema_score > chosen_score:
                chosen_kind = "ema"
                chosen_val = ema_val
                chosen_score = ema_score
            if chosen_score > best_score and chosen_kind == "ema":
                best_score = chosen_score
                tmp_ckpt = ckpt_path.with_suffix(".pt.tmp")
                torch.save(
                    {
                        "arch": "v4",
                        "config": model.config,
                        "state_dict": model.state_dict(),
                        "crf": model.crf.export_params(),
                        "vocab_file": vocab_path.name,
                        "val": chosen_val,
                        "source": "ema",
                    },
                    tmp_ckpt,
                )
                tmp_ckpt.replace(ckpt_path)
            ema.restore(model, backup)

        if chosen_score > best_score and chosen_kind == "raw":
            best_score = chosen_score
            tmp_ckpt = ckpt_path.with_suffix(".pt.tmp")
            torch.save(
                {
                    "arch": "v4",
                    "config": model.config,
                    "state_dict": model.state_dict(),
                    "crf": model.crf.export_params(),
                    "vocab_file": vocab_path.name,
                    "val": chosen_val,
                    "source": "raw",
                },
                tmp_ckpt,
            )
            tmp_ckpt.replace(ckpt_path)

        ep_time = time.perf_counter() - ep_start
        avg_loss = loss_sum / max(1, len(train_loader))
        history.append(
            {"epoch": epoch, "loss": round(avg_loss, 4), "time_s": round(ep_time, 1), "val_raw": raw_val, "val_ema": ema_val, "picked": chosen_kind}
        )
        print(
            f"Student v4 Ep {epoch}/{args.epochs} loss={avg_loss:.4f} time={ep_time:.1f}s "
            f"[{chosen_kind}] intent={chosen_val['intent_acc']:.4f} cat={chosen_val['category_acc']:.4f} "
            f"slot_f1={chosen_val['slot_span_f1']:.4f} exact={chosen_val['exact_frame_acc']:.4f}",
            flush=True,
        )

    total_time = time.perf_counter() - train_start
    best_ckpt = torch.load(ckpt_path, map_location=device, weights_only=True)
    model.load_state_dict(best_ckpt["state_dict"])
    test_metrics = evaluate_v4(model, test_loader, test_records, device) if test_loader else None
    gold_metrics = evaluate_v4(model, gold_loader, gold_records, device) if gold_loader else None
    peak_vram_mb = round(torch.cuda.max_memory_allocated() / (1024 ** 2), 1) if device.type == "cuda" else 0.0

    report = {
        "arch": "v4",
        "kd_enabled": use_kd,
        "alpha": alpha,
        "temperature": temp,
        "dropout": args.dropout,
        "ema_decay": args.ema_decay,
        "device": str(device),
        "params": model.count_parameters(),
        "train_samples": len(train_ds),
        "val_samples": len(val_ds),
        "peak_vram_mb": peak_vram_mb,
        "total_train_time_s": round(total_time, 1),
        "best_val": best_ckpt.get("val"),
        "best_source": best_ckpt.get("source"),
        "history": history,
        "test": test_metrics,
        "gold_eval": gold_metrics,
    }
    (out / "metrics_v4_pytorch.json").write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding="utf-8")
    print(f"STUDENT V4 DONE peak_vram={peak_vram_mb} MB time={total_time:.1f}s best_val={best_ckpt.get('val')}", flush=True)
    if test_metrics:
        print(f"STUDENT V4 TEST: {test_metrics}", flush=True)
    if gold_metrics:
        print(f"STUDENT V4 GOLD: {gold_metrics}", flush=True)


if __name__ == "__main__":
    main()
