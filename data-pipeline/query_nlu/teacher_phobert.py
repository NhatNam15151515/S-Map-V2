"""Fine-tune ViSoBERT/PhoBERT Teacher on GPU CUDA with length-bucketed batching and FP16 logit export."""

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
from transformers import AutoModel, AutoTokenizer

if __package__ is None or __package__ == "":
    sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from query_nlu.model import LinearChainCRF
from query_nlu.normalizer import normalize_query_rich
from query_nlu.postprocess import extract_entities, repair_bio_sequence, viterbi_decode
from query_nlu.schema import (
    CATEGORIES,
    CATEGORY_TO_ID,
    DEFAULT_MAX_WORDS,
    INTENTS,
    INTENT_TO_ID,
    SLOT_LABELS,
    SLOT_TO_ID,
)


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
    """Group similarly sized sequences into each batch to eliminate wasted padding."""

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


def encode_for_phobert(
    hf_tok,
    display_words: list[str],
    comma_before: list[int],
    max_len: int = 80,
) -> tuple[list[int], list[int], list[int], int]:
    """Word-by-word encoding for slow/SentencePiece tokenizers preserving exact word_first_pos."""
    cls_id = hf_tok.cls_token_id if hf_tok.cls_token_id is not None else 0
    sep_id = hf_tok.sep_token_id if hf_tok.sep_token_id is not None else 2
    unk_id = hf_tok.unk_token_id if hf_tok.unk_token_id is not None else 3
    comma_ids = hf_tok.encode(",", add_special_tokens=False) or []

    input_ids: list[int] = [cls_id]
    word_first_pos: list[int] = []
    limit = max_len - 1
    valid_words = 0

    for idx, word in enumerate(display_words[:DEFAULT_MAX_WORDS]):
        if idx < len(comma_before) and comma_before[idx] == 1 and comma_ids:
            if len(input_ids) + len(comma_ids) < limit:
                input_ids.extend(comma_ids)
        pieces = hf_tok.encode(word, add_special_tokens=False)
        if not pieces:
            pieces = [unk_id]
        if len(input_ids) >= limit:
            break
        remaining = limit - len(input_ids)
        if len(pieces) > remaining:
            pieces = pieces[:remaining]
        word_first_pos.append(len(input_ids))
        input_ids.extend(pieces)
        valid_words += 1

    input_ids.append(sep_id)
    attention_mask = [1] * len(input_ids)
    return input_ids, attention_mask, word_first_pos, valid_words


class PhobertTeacherDataset(Dataset):
    def __init__(self, records: list[dict], hf_tok, max_len: int = 80) -> None:
        self.samples: list[tuple[list[int], list[int], list[int], list[int], int, int, float, int]] = []
        self.lengths: list[int] = []
        for idx, rec in enumerate(records):
            if "display_words" in rec and "comma_before" in rec:
                d_words = rec["display_words"]
                c_before = rec["comma_before"]
            else:
                _a, d_words, c_before = normalize_query_rich(rec["raw"], max_words=DEFAULT_MAX_WORDS)
            ids, mask, w_pos, valid_w = encode_for_phobert(hf_tok, d_words, c_before, max_len=max_len)
            slot_ids = [SLOT_TO_ID[s] for s in rec["slots"][:valid_w]]
            self.samples.append((
                ids,
                mask,
                w_pos,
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


def make_collate_fn(pad_id: int):
    def collate(batch):
        max_seq = max(len(item[0]) for item in batch)
        max_words = max(1, max(len(item[2]) for item in batch))
        bsz = len(batch)

        input_ids = torch.full((bsz, max_seq), pad_id, dtype=torch.long)
        attention_mask = torch.zeros((bsz, max_seq), dtype=torch.long)
        word_first_pos = torch.zeros((bsz, max_words), dtype=torch.long)
        word_slots = torch.zeros((bsz, max_words), dtype=torch.long)
        word_mask = torch.zeros((bsz, max_words), dtype=torch.bool)
        intents = torch.zeros(bsz, dtype=torch.long)
        cats = torch.zeros(bsz, dtype=torch.long)
        near_me = torch.zeros(bsz, dtype=torch.float32)
        row_indices = torch.zeros(bsz, dtype=torch.long)

        for i, (ids, mask, w_pos, s_ids, intent, cat, nm, r_idx) in enumerate(batch):
            seq_len = len(ids)
            w_len = len(w_pos)
            input_ids[i, :seq_len] = torch.tensor(ids, dtype=torch.long)
            attention_mask[i, :seq_len] = torch.tensor(mask, dtype=torch.long)
            if w_len > 0:
                word_first_pos[i, :w_len] = torch.tensor(w_pos, dtype=torch.long)
                word_slots[i, :w_len] = torch.tensor(s_ids, dtype=torch.long)
                word_mask[i, :w_len] = True
            intents[i] = intent
            cats[i] = cat
            near_me[i] = nm
            row_indices[i] = r_idx
        return input_ids, attention_mask, word_first_pos, word_slots, word_mask, intents, cats, near_me, row_indices

    return collate


class PhobertQueryNluTeacher(nn.Module):
    def __init__(self, model_name: str, num_intents: int = 4, num_categories: int = 8, num_slots: int = 13) -> None:
        super().__init__()
        self.model_name = model_name
        self.encoder = AutoModel.from_pretrained(model_name)
        hidden_size = int(self.encoder.config.hidden_size)
        self.dropout = nn.Dropout(0.1)
        self.pool_proj = nn.Linear(hidden_size * 2, hidden_size)
        self.pool_norm = nn.LayerNorm(hidden_size)
        self.intent_head = nn.Linear(hidden_size, num_intents)
        self.category_head = nn.Linear(hidden_size, num_categories)
        self.near_me_head = nn.Linear(hidden_size, 1)
        self.slot_head = nn.Linear(hidden_size, num_slots)
        self.crf = LinearChainCRF(num_slots)

    def forward(
        self,
        input_ids: torch.Tensor,
        attention_mask: torch.Tensor,
        word_first_pos: torch.Tensor,
    ) -> tuple[torch.Tensor, torch.Tensor, torch.Tensor, torch.Tensor]:
        hidden = self.encoder(input_ids=input_ids, attention_mask=attention_mask).last_hidden_state
        cls_vec = hidden[:, 0, :]
        mask_f = attention_mask.unsqueeze(-1).to(hidden.dtype)
        mean_vec = (hidden * mask_f).sum(dim=1) / mask_f.sum(dim=1).clamp(min=1.0)
        pooled = self.pool_norm(F.gelu(self.pool_proj(torch.cat([cls_vec, mean_vec], dim=-1))))
        pooled = self.dropout(pooled)

        gather_idx = word_first_pos.unsqueeze(-1).expand(-1, -1, hidden.shape[-1])
        word_hidden = torch.gather(hidden, dim=1, index=gather_idx)
        slot_logits = self.slot_head(self.dropout(word_hidden))
        return (
            self.intent_head(pooled),
            self.category_head(pooled),
            self.near_me_head(pooled).squeeze(-1),
            slot_logits,
        )


@torch.no_grad()
def evaluate_teacher(
    model: PhobertQueryNluTeacher,
    loader: DataLoader,
    raw_records: list[dict],
    device: torch.device,
) -> dict:
    model.eval()
    crf_params = model.crf.export_params()
    intent_ok = cat_ok = near_tp = near_fp = near_fn = 0
    tok_ok = tok_total = span_tp = span_fp = span_fn = exact_frames = 0
    total = 0
    use_amp = device.type == "cuda"

    for inp, msk, w_pos, _w_slots, w_mask, intents, cats, near_me, r_indices in loader:
        bsz = inp.shape[0]
        inp = inp.to(device, non_blocking=True)
        msk = msk.to(device, non_blocking=True)
        w_pos = w_pos.to(device, non_blocking=True)
        with torch.amp.autocast("cuda", dtype=torch.float16, enabled=use_amp):
            i_log, c_log, n_log, s_log = model(inp, msk, w_pos)
        i_preds = i_log.float().argmax(dim=-1).cpu().tolist()
        c_preds = c_log.float().argmax(dim=-1).cpu().tolist()
        n_preds = (torch.sigmoid(n_log.float()) >= 0.5).long().cpu().tolist()
        s_cpu = s_log.float().cpu().tolist()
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
                    s_cpu[b][:w_len],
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


@torch.no_grad()
def export_teacher_logits(
    model: PhobertQueryNluTeacher,
    loader: DataLoader,
    num_samples: int,
    output_path: Path,
    device: torch.device,
) -> dict:
    model.eval()
    intent_buf = torch.empty((num_samples, len(INTENTS)), dtype=torch.float16)
    cat_buf = torch.empty((num_samples, len(CATEGORIES)), dtype=torch.float16)
    near_buf = torch.empty((num_samples,), dtype=torch.float16)
    slot_buf = torch.zeros((num_samples, DEFAULT_MAX_WORDS, len(SLOT_LABELS)), dtype=torch.float16)
    num_words_buf = torch.zeros((num_samples,), dtype=torch.int16)
    seen_mask = torch.zeros((num_samples,), dtype=torch.bool)

    use_amp = device.type == "cuda"
    t0 = time.perf_counter()
    done = 0
    for step_idx, (inp, msk, w_pos, _w_slots, w_mask, _i, _c, _n, r_indices) in enumerate(loader, start=1):
        inp = inp.to(device, non_blocking=True)
        msk = msk.to(device, non_blocking=True)
        w_pos = w_pos.to(device, non_blocking=True)
        with torch.amp.autocast("cuda", dtype=torch.float16, enabled=use_amp):
            i_log, c_log, n_log, s_log = model(inp, msk, w_pos)
        idx_cpu = r_indices.long()
        intent_buf[idx_cpu] = i_log.half().cpu()
        cat_buf[idx_cpu] = c_log.half().cpu()
        near_buf[idx_cpu] = n_log.half().cpu()
        w_max = min(DEFAULT_MAX_WORDS, s_log.shape[1])
        slot_buf[idx_cpu, :w_max, :] = s_log[:, :w_max, :].half().cpu()
        num_words_buf[idx_cpu] = w_mask.long().sum(dim=1).clamp(max=DEFAULT_MAX_WORDS).short()
        seen_mask[idx_cpu] = True
        done += idx_cpu.numel()
        if step_idx % 250 == 0:
            elapsed_now = time.perf_counter() - t0
            print(f"  export {done}/{num_samples} ({done/max(1e-6,elapsed_now):.0f} smp/s)", flush=True)

    if not bool(seen_mask.all().item()):
        missing = int((~seen_mask).sum().item())
        raise RuntimeError(f"teacher_logits export missed {missing} rows")

    tmp_path = output_path.with_suffix(".pt.tmp")
    torch.save(
        {
            "model_name": model.model_name,
            "num_samples": num_samples,
            "intent_logits": intent_buf,
            "category_logits": cat_buf,
            "near_me_logit": near_buf,
            "slot_logits": slot_buf,
            "num_words": num_words_buf,
        },
        tmp_path,
    )
    tmp_path.replace(output_path)
    elapsed = time.perf_counter() - t0
    size_mb = output_path.stat().st_size / 1_000_000
    print(f"Exported teacher logits: {num_samples} rows -> {output_path} ({size_mb:.1f} MB in {elapsed:.1f}s)", flush=True)
    return {"samples": num_samples, "size_mb": round(size_mb, 2), "time_s": round(elapsed, 1)}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--data-dir", type=Path, default=Path("data-pipeline/output/query_nlu_v4"))
    parser.add_argument("--model-name", default="uitnlp/visobert")
    parser.add_argument("--gold-eval", type=Path, default=Path(__file__).resolve().parent / "gold_eval.json")
    parser.add_argument("--resume-from", type=Path, default=None)
    parser.add_argument("--export-only", action="store_true")
    parser.add_argument("--epochs", type=int, default=1)
    parser.add_argument("--batch-size", type=int, default=96)
    parser.add_argument("--export-batch-size", type=int, default=256)
    parser.add_argument("--grad-accum", type=int, default=2)
    parser.add_argument("--max-len", type=int, default=80)
    parser.add_argument("--lr-backbone", type=float, default=2e-5)
    parser.add_argument("--lr-head", type=float, default=2e-4)
    parser.add_argument("--slot-loss-weight", type=float, default=2.5)
    parser.add_argument("--label-smoothing", type=float, default=0.02)
    parser.add_argument("--max-train-samples", type=int, default=0)
    parser.add_argument("--max-val-samples", type=int, default=0)
    parser.add_argument("--seed", type=int, default=202515)
    parser.add_argument("--device", default="auto")
    parser.add_argument("--export-logits", action="store_true")
    args = parser.parse_args()

    set_seed(args.seed)
    out = args.data_dir
    out.mkdir(parents=True, exist_ok=True)
    device = torch.device("cuda" if torch.cuda.is_available() else "cpu") if args.device == "auto" else torch.device(args.device)
    print(f"Loading tokenizer & dataset for teacher={args.model_name} device={device}...", flush=True)

    try:
        hf_tok = AutoTokenizer.from_pretrained(args.model_name)
    except Exception:
        hf_tok = AutoTokenizer.from_pretrained(args.model_name, use_fast=False)
    pad_id = hf_tok.pad_token_id if hf_tok.pad_token_id is not None else 1
    collate_fn = make_collate_fn(pad_id)

    train_records = load_jsonl(out / "train.jsonl", args.max_train_samples)
    val_records = load_jsonl(out / "val.jsonl", args.max_val_samples)
    gold_records = json.loads(args.gold_eval.read_text(encoding="utf-8")) if args.gold_eval.is_file() else []

    t_enc = time.perf_counter()
    train_ds = PhobertTeacherDataset(train_records, hf_tok, max_len=args.max_len)
    val_ds = PhobertTeacherDataset(val_records, hf_tok, max_len=args.max_len)
    gold_ds = PhobertTeacherDataset(gold_records, hf_tok, max_len=args.max_len) if gold_records else None
    print(f"Encoded train={len(train_ds)} val={len(val_ds)} gold={len(gold_ds) if gold_ds else 0} in {time.perf_counter() - t_enc:.1f}s", flush=True)

    pin = device.type == "cuda"
    train_sampler = LengthBucketBatchSampler(train_ds.lengths, args.batch_size, shuffle=True, seed=args.seed)
    val_sampler = LengthBucketBatchSampler(val_ds.lengths, max(128, args.export_batch_size), shuffle=False)
    train_loader = DataLoader(train_ds, batch_sampler=train_sampler, collate_fn=collate_fn, pin_memory=pin)
    val_loader = DataLoader(val_ds, batch_sampler=val_sampler, collate_fn=collate_fn, pin_memory=pin)
    gold_loader = DataLoader(gold_ds, batch_size=69, shuffle=False, collate_fn=collate_fn, pin_memory=pin) if gold_ds else None

    if device.type == "cuda":
        torch.cuda.reset_peak_memory_stats()

    model = PhobertQueryNluTeacher(args.model_name, len(INTENTS), len(CATEGORIES), len(SLOT_LABELS)).to(device)
    total_params = sum(p.numel() for p in model.parameters())
    print(f"Teacher params: {total_params:,}", flush=True)

    ckpt_path = out / "teacher_best.pt"
    resume_path = args.resume_from if args.resume_from is not None else (ckpt_path if args.export_only else None)
    if resume_path is not None and resume_path.is_file():
        res_ckpt = torch.load(resume_path, map_location=device, weights_only=True)
        model.load_state_dict(res_ckpt["state_dict"])
        print(f"Resumed teacher weights from {resume_path} (prev val={res_ckpt.get('val')})", flush=True)

    history: list[dict] = []
    train_start = time.perf_counter()

    if not args.export_only:
        backbone_params = list(model.encoder.parameters())
        backbone_ids = {id(p) for p in backbone_params}
        head_params = [p for p in model.parameters() if id(p) not in backbone_ids]
        optimizer = torch.optim.AdamW(
            [
                {"params": backbone_params, "lr": args.lr_backbone, "weight_decay": 0.01},
                {"params": head_params, "lr": args.lr_head, "weight_decay": 0.01},
            ]
        )
        total_opt_steps = max(1, math.ceil(len(train_loader) / max(1, args.grad_accum)) * args.epochs)
        warmup_steps = max(1, int(total_opt_steps * 0.08))

        def lr_lambda(step: int) -> float:
            if step < warmup_steps:
                return float(step + 1) / float(warmup_steps)
            progress = float(step - warmup_steps) / float(max(1, total_opt_steps - warmup_steps))
            return max(0.05, 0.5 * (1.0 + math.cos(math.pi * progress)))

        scheduler = torch.optim.lr_scheduler.LambdaLR(optimizer, lr_lambda)
        use_amp = device.type == "cuda"
        scaler = torch.amp.GradScaler("cuda", enabled=use_amp)
        ce_intent = nn.CrossEntropyLoss(label_smoothing=args.label_smoothing)
        ce_cat = nn.CrossEntropyLoss(label_smoothing=args.label_smoothing)
        bce_near = nn.BCEWithLogitsLoss()

        best_score = -1.0
        for epoch in range(1, args.epochs + 1):
            model.train()
            ep_start = time.perf_counter()
            loss_sum = 0.0
            seen_samples = 0
            optimizer.zero_grad(set_to_none=True)
            num_batches = len(train_loader)

            for step_idx, (inp, msk, w_pos, w_slots, w_mask, intents, cats, near_me, _r_idx) in enumerate(train_loader, start=1):
                bsz = inp.shape[0]
                inp = inp.to(device, non_blocking=True)
                msk = msk.to(device, non_blocking=True)
                w_pos = w_pos.to(device, non_blocking=True)
                w_slots = w_slots.to(device, non_blocking=True)
                w_mask = w_mask.to(device, non_blocking=True)
                intents = intents.to(device, non_blocking=True)
                cats = cats.to(device, non_blocking=True)
                near_me = near_me.to(device, non_blocking=True)

                with torch.amp.autocast("cuda", dtype=torch.float16, enabled=use_amp):
                    i_log, c_log, n_log, s_log = model(inp, msk, w_pos)
                    slot_loss = model.crf.neg_log_likelihood(s_log, w_slots, w_mask)
                    loss = (
                        ce_intent(i_log.float(), intents)
                        + ce_cat(c_log.float(), cats)
                        + 0.5 * bce_near(n_log.float(), near_me)
                        + args.slot_loss_weight * slot_loss
                    )
                    scaled_loss = loss / max(1, args.grad_accum)

                scaler.scale(scaled_loss).backward()
                loss_sum += float(loss.item())
                seen_samples += bsz

                if step_idx % max(1, args.grad_accum) == 0 or step_idx == num_batches:
                    scaler.unscale_(optimizer)
                    torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0)
                    scaler.step(optimizer)
                    scaler.update()
                    optimizer.zero_grad(set_to_none=True)
                    scheduler.step()

                if step_idx % 250 == 0:
                    elapsed = max(1e-6, time.perf_counter() - ep_start)
                    rate = seen_samples / elapsed
                    eta_s = (len(train_ds) - seen_samples) / max(1e-6, rate)
                    print(
                        f"  ep {epoch} step {step_idx}/{num_batches} loss={loss_sum/step_idx:.4f} "
                        f"({rate:.0f} smp/s, eta={eta_s:.0f}s)",
                        flush=True,
                    )

            val_metrics = evaluate_teacher(model, val_loader, val_records, device)
            score = 0.30 * val_metrics["intent_acc"] + 0.15 * val_metrics["category_acc"] + 0.55 * val_metrics["slot_span_f1"]
            ep_time = time.perf_counter() - ep_start
            avg_loss = loss_sum / max(1, num_batches)
            history.append({"epoch": epoch, "loss": round(avg_loss, 4), "time_s": round(ep_time, 1), "val": val_metrics})
            print(
                f"Teacher Epoch {epoch}/{args.epochs} loss={avg_loss:.4f} time={ep_time:.1f}s "
                f"val_intent={val_metrics['intent_acc']:.4f} val_cat={val_metrics['category_acc']:.4f} "
                f"val_slot_f1={val_metrics['slot_span_f1']:.4f} val_exact={val_metrics['exact_frame_acc']:.4f}",
                flush=True,
            )
            if score > best_score:
                best_score = score
                tmp_ckpt = ckpt_path.with_suffix(".pt.tmp")
                torch.save({"model_name": args.model_name, "state_dict": model.state_dict(), "val": val_metrics}, tmp_ckpt)
                tmp_ckpt.replace(ckpt_path)

        best_ckpt = torch.load(ckpt_path, map_location=device, weights_only=True)
        model.load_state_dict(best_ckpt["state_dict"])
        final_val = best_ckpt.get("val")
    else:
        final_val = evaluate_teacher(model, val_loader, val_records, device)
        print(f"TEACHER VAL (export-only): {final_val}", flush=True)

    total_time = time.perf_counter() - train_start
    gold_metrics = evaluate_teacher(model, gold_loader, gold_records, device) if gold_loader else None
    peak_vram_mb = round(torch.cuda.max_memory_allocated() / (1024 ** 2), 1) if device.type == "cuda" else 0.0

    export_info = None
    if args.export_logits or args.export_only:
        exp_sampler = LengthBucketBatchSampler(train_ds.lengths, args.export_batch_size, shuffle=False)
        export_loader = DataLoader(train_ds, batch_sampler=exp_sampler, collate_fn=collate_fn, pin_memory=pin)
        export_info = export_teacher_logits(model, export_loader, len(train_ds), out / "teacher_logits.pt", device)

    report = {
        "model_name": args.model_name,
        "device": str(device),
        "params": total_params,
        "train_samples": len(train_ds),
        "val_samples": len(val_ds),
        "batch_size": args.batch_size,
        "grad_accum": args.grad_accum,
        "peak_vram_mb": peak_vram_mb,
        "total_train_time_s": round(total_time, 1),
        "history": history,
        "val": final_val,
        "gold_eval": gold_metrics,
        "logits_export": export_info,
    }
    (out / "teacher_metrics.json").write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding="utf-8")
    print(f"TEACHER DONE peak_vram={peak_vram_mb} MB time={total_time:.1f}s", flush=True)
    if gold_metrics:
        print(f"TEACHER GOLD: {gold_metrics}", flush=True)


if __name__ == "__main__":
    main()
