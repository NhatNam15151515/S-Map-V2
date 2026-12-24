"""Train TinyQueryNluModel on real S-Map POI/address datasets and evaluate test + gold sets."""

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
from torch.utils.data import DataLoader, Dataset

# Allow running directly via `python data-pipeline/query_nlu/train.py`.
if __package__ is None or __package__ == "":
    sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from query_nlu.dataset_gen import generate_dataset
from query_nlu.model import TinyQueryNluModel
from query_nlu.normalizer import normalize_query_words
from query_nlu.postprocess import align_word_predictions, extract_entities
from query_nlu.schema import (
    CATEGORIES,
    CATEGORY_TO_ID,
    DEFAULT_MAX_SEQ_LEN,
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


def load_jsonl(path: Path) -> list[dict]:
    items: list[dict] = []
    with path.open(encoding="utf-8") as fh:
        for line in fh:
            line = line.strip()
            if line:
                items.append(json.loads(line))
    return items


class QueryNluDataset(Dataset):
    def __init__(self, records: list[dict], tokenizer: WordPieceTokenizer, max_seq_len: int) -> None:
        self.samples: list[tuple[list[int], list[int], list[int], list[int], int, int, float]] = []
        for rec in records:
            words = rec.get("words") or normalize_query_words(rec["raw"])
            slots = rec["slots"]
            input_ids, mask, word_ids = tokenizer.encode_words(words, max_seq_len=max_seq_len, pad_to_max=False)
            slot_ids: list[int] = []
            seen: set[int] = set()
            for w_idx in word_ids:
                if 0 <= w_idx < len(slots) and w_idx not in seen:
                    slot_ids.append(SLOT_TO_ID[slots[w_idx]])
                    seen.add(w_idx)
                else:
                    slot_ids.append(-100)
            self.samples.append((
                input_ids,
                mask,
                slot_ids,
                word_ids,
                INTENT_TO_ID[rec["intent"]],
                CATEGORY_TO_ID[rec["category"]],
                float(rec["near_me"]),
            ))
        self.raw_records = records

    def __len__(self) -> int:
        return len(self.samples)

    def __getitem__(self, idx: int):
        return self.samples[idx]


def collate_batch(batch):
    max_len = max(len(item[0]) for item in batch)
    batch_size = len(batch)
    input_ids = torch.full((batch_size, max_len), PAD_ID, dtype=torch.long)
    attention_mask = torch.zeros((batch_size, max_len), dtype=torch.long)
    slot_ids = torch.full((batch_size, max_len), -100, dtype=torch.long)
    intents = torch.zeros(batch_size, dtype=torch.long)
    categories = torch.zeros(batch_size, dtype=torch.long)
    near_me = torch.zeros(batch_size, dtype=torch.float32)

    for i, (ids, mask, s_ids, _w_ids, intent, cat, nm) in enumerate(batch):
        length = len(ids)
        input_ids[i, :length] = torch.tensor(ids, dtype=torch.long)
        attention_mask[i, :length] = torch.tensor(mask, dtype=torch.long)
        slot_ids[i, :length] = torch.tensor(s_ids, dtype=torch.long)
        intents[i] = intent
        categories[i] = cat
        near_me[i] = nm
    return input_ids, attention_mask, slot_ids, intents, categories, near_me


@torch.no_grad()
def evaluate_pytorch(
    model: TinyQueryNluModel,
    dataset: QueryNluDataset,
    device: torch.device,
    batch_size: int = 256,
) -> dict:
    model.eval()
    intent_correct = 0
    cat_correct = 0
    near_tp = near_fp = near_fn = 0
    token_correct = token_total = 0
    span_tp = span_fp = span_fn = 0
    exact_frames = 0
    total = len(dataset)

    for start in range(0, total, batch_size):
        chunk = dataset.samples[start : start + batch_size]
        max_len = max(len(item[0]) for item in chunk)
        inp = torch.full((len(chunk), max_len), PAD_ID, dtype=torch.long, device=device)
        msk = torch.zeros((len(chunk), max_len), dtype=torch.long, device=device)
        for i, item in enumerate(chunk):
            length = len(item[0])
            inp[i, :length] = torch.tensor(item[0], dtype=torch.long, device=device)
            msk[i, :length] = torch.tensor(item[1], dtype=torch.long, device=device)

        i_logits, c_logits, n_logits, s_logits = model(inp, msk)
        i_preds = i_logits.argmax(dim=-1).cpu().tolist()
        c_preds = c_logits.argmax(dim=-1).cpu().tolist()
        n_preds = (torch.sigmoid(n_logits) >= 0.5).long().cpu().tolist()
        s_cpu = s_logits.cpu().tolist()

        for offset, item in enumerate(chunk):
            rec = dataset.raw_records[start + offset]
            words = rec.get("words") or normalize_query_words(rec["raw"])
            gold_slots = rec["slots"][: len(words)]
            word_ids = item[3]
            pred_slots, _ = align_word_predictions(len(words), word_ids, s_cpu[offset][: len(word_ids)])

            i_ok = i_preds[offset] == item[4]
            c_ok = c_preds[offset] == item[5]
            n_gold = int(round(item[6]))
            n_pred = n_preds[offset]
            intent_correct += int(i_ok)
            cat_correct += int(c_ok)
            if n_pred == 1 and n_gold == 1:
                near_tp += 1
            elif n_pred == 1 and n_gold == 0:
                near_fp += 1
            elif n_pred == 0 and n_gold == 1:
                near_fn += 1

            for p_lbl, g_lbl in zip(pred_slots, gold_slots):
                token_total += 1
                token_correct += int(p_lbl == g_lbl)

            pred_spans = set(extract_entities(words, pred_slots))
            gold_spans = set(extract_entities(words, gold_slots))
            tp = len(pred_spans & gold_spans)
            span_tp += tp
            span_fp += len(pred_spans - gold_spans)
            span_fn += len(gold_spans - pred_spans)
            if i_ok and c_ok and (n_pred == n_gold) and pred_spans == gold_spans:
                exact_frames += 1

    near_f1 = (2 * near_tp) / max(1, 2 * near_tp + near_fp + near_fn)
    slot_f1 = (2 * span_tp) / max(1, 2 * span_tp + span_fp + span_fn)
    return {
        "samples": total,
        "intent_acc": round(intent_correct / max(1, total), 4),
        "category_acc": round(cat_correct / max(1, total), 4),
        "near_me_f1": round(near_f1, 4),
        "slot_token_acc": round(token_correct / max(1, token_total), 4),
        "slot_span_f1": round(slot_f1, 4),
        "exact_frame_acc": round(exact_frames / max(1, total), 4),
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--packs-dir", type=Path, help="Directory with v1.1.0 province zip packs")
    parser.add_argument("--poi-db", type=Path, help="Optional national vietnam_poi.db")
    parser.add_argument("--output-dir", type=Path, default=Path("data-pipeline/output/query_nlu"))
    parser.add_argument("--gold-eval", type=Path, default=Path(__file__).resolve().parent / "gold_eval.json")
    parser.add_argument("--num-samples", type=int, default=100000)
    parser.add_argument("--epochs", type=int, default=6)
    parser.add_argument("--batch-size", type=int, default=256)
    parser.add_argument("--lr", type=float, default=2e-3)
    parser.add_argument("--vocab-size", type=int, default=8192)
    parser.add_argument("--max-seq-len", type=int, default=DEFAULT_MAX_SEQ_LEN)
    parser.add_argument("--d-model", type=int, default=128)
    parser.add_argument("--n-heads", type=int, default=4)
    parser.add_argument("--n-layers", type=int, default=3)
    parser.add_argument("--d-ff", type=int, default=384)
    parser.add_argument("--seed", type=int, default=202512)
    parser.add_argument("--device", default="auto")
    parser.add_argument("--skip-gen", action="store_true", help="Reuse existing train/val/test jsonl")
    parser.add_argument("--force-regen", action="store_true", help="Force regenerating jsonl dataset and vocab")
    parser.add_argument("--slot-loss-weight", type=float, default=2.5)
    parser.add_argument("--label-smoothing", type=float, default=0.02)
    args = parser.parse_args()

    set_seed(args.seed)
    out = args.output_dir
    out.mkdir(parents=True, exist_ok=True)

    should_gen = args.force_regen or not args.skip_gen or not (out / "train.jsonl").is_file()
    if should_gen:
        print("Generating dataset from real S-Map data...", flush=True)
        t0 = time.perf_counter()
        summary = generate_dataset(args.packs_dir, args.poi_db, out, args.num_samples, args.seed)
        print(f"Dataset generated in {time.perf_counter() - t0:.1f}s: {summary['counts']}", flush=True)

    train_records = load_jsonl(out / "train.jsonl")
    val_records = load_jsonl(out / "val.jsonl")
    test_records = load_jsonl(out / "test.jsonl")
    gold_records = json.loads(args.gold_eval.read_text(encoding="utf-8")) if args.gold_eval.is_file() else []

    vocab_path = out / "vocab.txt"
    if args.force_regen or not args.skip_gen or not vocab_path.is_file():
        print(f"Training WordPiece vocab (size={args.vocab_size})...", flush=True)
        vocab_count = train_wordpiece_vocab(
            (" ".join(r["words"]) for r in train_records),
            vocab_path,
            vocab_size=args.vocab_size,
        )
        print(f"Vocab saved: {vocab_count} tokens", flush=True)

    tokenizer = WordPieceTokenizer.from_file(vocab_path)
    train_ds = QueryNluDataset(train_records, tokenizer, args.max_seq_len)
    val_ds = QueryNluDataset(val_records, tokenizer, args.max_seq_len)
    test_ds = QueryNluDataset(test_records, tokenizer, args.max_seq_len)
    gold_ds = QueryNluDataset(gold_records, tokenizer, args.max_seq_len) if gold_records else None

    if args.device == "auto":
        device = torch.device("cuda" if torch.cuda.is_available() else "cpu")
    else:
        device = torch.device(args.device)
    print(f"Training on device={device}", flush=True)

    model = TinyQueryNluModel(
        vocab_size=tokenizer.vocab_size,
        max_seq_len=args.max_seq_len,
        d_model=args.d_model,
        n_heads=args.n_heads,
        n_layers=args.n_layers,
        d_ff=args.d_ff,
        num_intents=len(INTENTS),
        num_categories=len(CATEGORIES),
        num_slots=len(SLOT_LABELS),
    ).to(device)
    print(f"Model params: {model.count_parameters():,}", flush=True)

    loader = DataLoader(
        train_ds,
        batch_size=args.batch_size,
        shuffle=True,
        collate_fn=collate_batch,
        pin_memory=(device.type == "cuda"),
    )
    optimizer = torch.optim.AdamW(model.parameters(), lr=args.lr, weight_decay=0.01)
    total_steps = len(loader) * args.epochs
    warmup_steps = max(1, int(total_steps * 0.1))

    def lr_lambda(step: int) -> float:
        if step < warmup_steps:
            return float(step + 1) / float(warmup_steps)
        progress = float(step - warmup_steps) / float(max(1, total_steps - warmup_steps))
        return max(0.05, 0.5 * (1.0 + math.cos(math.pi * progress)))

    scheduler = torch.optim.lr_scheduler.LambdaLR(optimizer, lr_lambda)
    ce_intent = nn.CrossEntropyLoss(label_smoothing=args.label_smoothing)
    ce_cat = nn.CrossEntropyLoss(label_smoothing=args.label_smoothing)
    bce_near = nn.BCEWithLogitsLoss()
    ce_slot = nn.CrossEntropyLoss(ignore_index=-100)

    best_score = -1.0
    history: list[dict] = []
    ckpt_path = out / "best.pt"
    train_start = time.perf_counter()

    for epoch in range(1, args.epochs + 1):
        model.train()
        ep_start = time.perf_counter()
        loss_sum = 0.0
        for inp, msk, s_ids, intents, cats, near_me in loader:
            inp = inp.to(device)
            msk = msk.to(device)
            s_ids = s_ids.to(device)
            intents = intents.to(device)
            cats = cats.to(device)
            near_me = near_me.to(device)

            optimizer.zero_grad(set_to_none=True)
            i_logits, c_logits, n_logits, s_logits = model(inp, msk)
            loss = (
                ce_intent(i_logits, intents)
                + ce_cat(c_logits, cats)
                + 0.5 * bce_near(n_logits, near_me)
                + args.slot_loss_weight * ce_slot(s_logits.view(-1, len(SLOT_LABELS)), s_ids.view(-1))
            )
            loss.backward()
            torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0)
            optimizer.step()
            scheduler.step()
            loss_sum += float(loss.item())

        val_metrics = evaluate_pytorch(model, val_ds, device)
        score = 0.30 * val_metrics["intent_acc"] + 0.15 * val_metrics["category_acc"] + 0.55 * val_metrics["slot_span_f1"]
        ep_time = time.perf_counter() - ep_start
        avg_loss = loss_sum / max(1, len(loader))
        entry = {"epoch": epoch, "loss": round(avg_loss, 4), "time_s": round(ep_time, 1), "val": val_metrics}
        history.append(entry)
        print(
            f"Epoch {epoch}/{args.epochs} loss={avg_loss:.4f} time={ep_time:.1f}s "
            f"val_intent={val_metrics['intent_acc']:.4f} val_cat={val_metrics['category_acc']:.4f} "
            f"val_slot_f1={val_metrics['slot_span_f1']:.4f} val_exact={val_metrics['exact_frame_acc']:.4f}",
            flush=True,
        )
        if score > best_score:
            best_score = score
            torch.save({"config": model.config, "state_dict": model.state_dict(), "val": val_metrics}, ckpt_path)

    total_time = time.perf_counter() - train_start
    best_ckpt = torch.load(ckpt_path, map_location=device, weights_only=True)
    model.load_state_dict(best_ckpt["state_dict"])
    test_metrics = evaluate_pytorch(model, test_ds, device)
    gold_metrics = evaluate_pytorch(model, gold_ds, device) if gold_ds else None

    report = {
        "device": str(device),
        "params": model.count_parameters(),
        "total_train_time_s": round(total_time, 1),
        "history": history,
        "test": test_metrics,
        "gold_eval": gold_metrics,
    }
    (out / "metrics_pytorch.json").write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding="utf-8")
    print(f"TEST: {test_metrics}", flush=True)
    if gold_metrics:
        print(f"GOLD: {gold_metrics}", flush=True)


if __name__ == "__main__":
    main()
