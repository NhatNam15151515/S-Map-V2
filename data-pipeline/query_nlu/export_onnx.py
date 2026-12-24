"""Export TinyQueryNluModel to ONNX FP32 + dynamic INT8 and benchmark accuracy/latency."""

import argparse
import json
import sys
import time
from pathlib import Path

import numpy as np
import onnx
import onnxruntime as ort
import torch
from onnxruntime.quantization import QuantType, quantize_dynamic

if __package__ is None or __package__ == "":
    sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from query_nlu.model import QueryNluV4Model, TinyQueryNluModel
from query_nlu.normalizer import compute_word_feature_bits, normalize_query_rich, normalize_query_words
from query_nlu.postprocess import align_word_predictions, decode_prediction, extract_entities
from query_nlu.schema import (
    CATEGORY_TO_ID,
    DEFAULT_CONFIDENCE_THRESHOLD,
    INTENT_TO_ID,
    export_schema_config,
)
from query_nlu.wordpiece import WordPieceTokenizer

DEMO_QUERIES: tuple[str, ...] = (
    "chỉ đường tới cây xăng gần đây",
    "đổ xăng gần đây",
    "tìm quán phở ngon quận 1",
    "rút tiền ở đâu gần nhất",
    "bánh mì huỳnh hoa 26 lê thị riêng q1",
    "185 xuyệt 12 ni sư huỳnh liên tân bình",
    "Số 68 Đường số 10 Bình Tân",
    "142 nguyen suyy tan phu",
    "49 d9 phu lam",
    "highlands coffee quan 3",
    "quận 3 phở hòa pasteur",
    "nhà thuốc gần đây",
    "chỗ ngủ đà lạt",
    "37 Bến Lội, Bình Trị Đông A, Quận Bình Tân",
    "55 Đường Thắng Nhì, Thắng Hải, Hàm Tân, Bình Thuận",
)


def load_jsonl(path: Path) -> list[dict]:
    items: list[dict] = []
    with path.open(encoding="utf-8") as fh:
        for line in fh:
            line = line.strip()
            if line:
                items.append(json.loads(line))
    return items


def create_session(onnx_path: Path, threads: int = 1) -> ort.InferenceSession:
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = threads
    opts.inter_op_num_threads = 1
    opts.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
    return ort.InferenceSession(str(onnx_path), sess_options=opts, providers=["CPUExecutionProvider"])


def _encode_inputs(
    tokenizer: WordPieceTokenizer,
    raw: str,
    max_seq_len: int,
    is_v4: bool,
    precomputed: dict | None = None,
) -> tuple[list[str], dict[str, np.ndarray], list[int]]:
    if is_v4:
        if precomputed and "display_words" in precomputed and "comma_before" in precomputed:
            a_words = precomputed["words"]
            d_words = precomputed["display_words"]
            c_before = precomputed["comma_before"]
        else:
            a_words, d_words, c_before = normalize_query_rich(raw)
        feat_bits = compute_word_feature_bits(a_words, d_words, c_before)
        ids, mask, word_ids, feat_ids = tokenizer.encode_words_with_features(
            d_words, feat_bits, max_seq_len=max_seq_len, pad_to_max=False
        )
        feeds = {
            "input_ids": np.array([ids], dtype=np.int64),
            "attention_mask": np.array([mask], dtype=np.int64),
            "feat_ids": np.array([feat_ids], dtype=np.int64),
        }
        return a_words, feeds, word_ids
    a_words = (precomputed.get("words") if precomputed else None) or normalize_query_words(raw)
    ids, mask, word_ids = tokenizer.encode_words(a_words, max_seq_len=max_seq_len, pad_to_max=False)
    feeds = {
        "input_ids": np.array([ids], dtype=np.int64),
        "attention_mask": np.array([mask], dtype=np.int64),
    }
    return a_words, feeds, word_ids


def evaluate_onnx(
    session: ort.InferenceSession,
    records: list[dict],
    tokenizer: WordPieceTokenizer,
    max_seq_len: int,
    is_v4: bool = False,
    crf_params: dict | None = None,
) -> dict:
    intent_ok = cat_ok = near_tp = near_fp = near_fn = 0
    tok_ok = tok_total = span_tp = span_fp = span_fn = exact_frames = 0
    total = len(records)

    for rec in records:
        words, feeds, word_ids = _encode_inputs(tokenizer, rec["raw"], max_seq_len, is_v4, precomputed=rec)
        gold_slots = rec["slots"][: len(words)]
        i_logits, c_logits, n_logit, s_logits = session.run(None, feeds)

        i_pred = int(np.argmax(i_logits[0]))
        c_pred = int(np.argmax(c_logits[0]))
        n_pred = 1 if float(n_logit[0]) >= 0.0 else 0
        pred_slots, _ = align_word_predictions(len(words), word_ids, s_logits[0].tolist(), crf_params=crf_params)

        i_match = i_pred == INTENT_TO_ID[rec["intent"]]
        c_match = c_pred == CATEGORY_TO_ID[rec["category"]]
        n_gold = int(rec["near_me"])
        intent_ok += int(i_match)
        cat_ok += int(c_match)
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
        tp = len(pred_spans & gold_spans)
        span_tp += tp
        span_fp += len(pred_spans - gold_spans)
        span_fn += len(gold_spans - pred_spans)
        if i_match and c_match and n_pred == n_gold and pred_spans == gold_spans:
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


def benchmark_latency(
    onnx_path: Path,
    tokenizer: WordPieceTokenizer,
    max_seq_len: int,
    threads: int,
    runs: int = 200,
    is_v4: bool = False,
) -> dict:
    session = create_session(onnx_path, threads=threads)
    encoded = [_encode_inputs(tokenizer, q, max_seq_len, is_v4)[1] for q in DEMO_QUERIES]
    # Warmup
    for feeds in encoded:
        session.run(None, feeds)
    timings_ms: list[float] = []
    for idx in range(runs):
        feeds = encoded[idx % len(encoded)]
        t0 = time.perf_counter()
        session.run(None, feeds)
        timings_ms.append((time.perf_counter() - t0) * 1000.0)
    arr = np.array(timings_ms)
    return {
        "threads": threads,
        "runs": runs,
        "mean_ms": round(float(arr.mean()), 3),
        "p50_ms": round(float(np.percentile(arr, 50)), 3),
        "p95_ms": round(float(np.percentile(arr, 95)), 3),
    }


def run_demo(
    session: ort.InferenceSession,
    tokenizer: WordPieceTokenizer,
    max_seq_len: int,
    is_v4: bool = False,
    crf_params: dict | None = None,
) -> list[dict]:
    outputs: list[dict] = []
    for raw in DEMO_QUERIES:
        words, feeds, word_ids = _encode_inputs(tokenizer, raw, max_seq_len, is_v4)
        i_logits, c_logits, n_logit, s_logits = session.run(None, feeds)
        plan = decode_prediction(
            raw_query=raw,
            words=words,
            word_ids=word_ids,
            intent_logits=i_logits[0].tolist(),
            category_logits=c_logits[0].tolist(),
            near_me_logit=float(n_logit[0]),
            slot_logits=s_logits[0].tolist(),
            confidence_threshold=DEFAULT_CONFIDENCE_THRESHOLD,
            crf_params=crf_params,
        )
        outputs.append(plan.to_dict())
    return outputs


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--model-dir", type=Path, default=Path("data-pipeline/output/query_nlu"))
    parser.add_argument("--gold-eval", type=Path, default=Path(__file__).resolve().parent / "gold_eval.json")
    parser.add_argument("--quant-mode", choices=("all", "matmul"), default="all")
    parser.add_argument("--max-test-samples", type=int, default=0)
    args = parser.parse_args()

    out = args.model_dir
    ckpt = torch.load(out / "best.pt", map_location="cpu", weights_only=True)
    cfg = ckpt["config"]
    arch = ckpt.get("arch", "v1")
    is_v4 = arch == "v4"
    crf_params = ckpt.get("crf") if is_v4 else None

    if is_v4:
        model = QueryNluV4Model(**cfg)
        vocab_name = ckpt.get("vocab_file", "vocab_v4.txt")
        vocab_path = out / vocab_name if (out / vocab_name).is_file() else out / "vocab.txt"
    else:
        model = TinyQueryNluModel(**cfg)
        vocab_path = out / "vocab.txt"
    model.load_state_dict(ckpt["state_dict"])
    model.eval()

    max_seq_len = int(cfg["max_seq_len"])
    fp32_path = out / "query_nlu_fp32.onnx"
    int8_path = out / "query_nlu_int8.onnx"
    dummy_ids = torch.ones((1, 12), dtype=torch.long)
    dummy_mask = torch.ones((1, 12), dtype=torch.long)

    print(f"Exporting FP32 ONNX (arch={arch}) -> {fp32_path} (opset=17, dynamo=False)...", flush=True)
    if is_v4:
        dummy_feat = torch.zeros((1, 12), dtype=torch.long)
        dummy_inputs = (dummy_ids, dummy_mask, dummy_feat)
        input_names = ["input_ids", "attention_mask", "feat_ids"]
        dynamic_axes = {
            "input_ids": {0: "batch", 1: "seq_len"},
            "attention_mask": {0: "batch", 1: "seq_len"},
            "feat_ids": {0: "batch", 1: "seq_len"},
            "intent_logits": {0: "batch"},
            "category_logits": {0: "batch"},
            "near_me_logit": {0: "batch"},
            "slot_logits": {0: "batch", 1: "seq_len"},
        }
    else:
        dummy_inputs = (dummy_ids, dummy_mask)
        input_names = ["input_ids", "attention_mask"]
        dynamic_axes = {
            "input_ids": {0: "batch", 1: "seq_len"},
            "attention_mask": {0: "batch", 1: "seq_len"},
            "intent_logits": {0: "batch"},
            "category_logits": {0: "batch"},
            "near_me_logit": {0: "batch"},
            "slot_logits": {0: "batch", 1: "seq_len"},
        }

    torch.onnx.export(
        model,
        dummy_inputs,
        str(fp32_path),
        input_names=input_names,
        output_names=["intent_logits", "category_logits", "near_me_logit", "slot_logits"],
        dynamic_axes=dynamic_axes,
        opset_version=17,
        dynamo=False,
    )
    onnx.checker.check_model(str(fp32_path))

    op_types = None if args.quant_mode == "all" else ["MatMul", "Gemm"]
    print(f"Quantizing to dynamic INT8 ({args.quant_mode}) -> {int8_path}...", flush=True)
    quantize_dynamic(
        model_input=str(fp32_path),
        model_output=str(int8_path),
        weight_type=QuantType.QUInt8,
        op_types_to_quantize=op_types,
    )
    onnx.checker.check_model(str(int8_path))

    tokenizer = WordPieceTokenizer.from_file(vocab_path)
    test_records = load_jsonl(out / "test.jsonl")
    if 0 < args.max_test_samples < len(test_records):
        test_records = test_records[: args.max_test_samples]
    gold_records = json.loads(args.gold_eval.read_text(encoding="utf-8")) if args.gold_eval.is_file() else []

    fp32_sess = create_session(fp32_path, threads=1)
    int8_sess = create_session(int8_path, threads=1)

    fp32_test = evaluate_onnx(fp32_sess, test_records, tokenizer, max_seq_len, is_v4=is_v4, crf_params=crf_params)
    int8_test = evaluate_onnx(int8_sess, test_records, tokenizer, max_seq_len, is_v4=is_v4, crf_params=crf_params)
    fp32_gold = evaluate_onnx(fp32_sess, gold_records, tokenizer, max_seq_len, is_v4=is_v4, crf_params=crf_params) if gold_records else None
    int8_gold = evaluate_onnx(int8_sess, gold_records, tokenizer, max_seq_len, is_v4=is_v4, crf_params=crf_params) if gold_records else None

    lat_fp32_t1 = benchmark_latency(fp32_path, tokenizer, max_seq_len, threads=1, is_v4=is_v4)
    lat_int8_t1 = benchmark_latency(int8_path, tokenizer, max_seq_len, threads=1, is_v4=is_v4)
    lat_int8_t2 = benchmark_latency(int8_path, tokenizer, max_seq_len, threads=2, is_v4=is_v4)
    demos = run_demo(int8_sess, tokenizer, max_seq_len, is_v4=is_v4, crf_params=crf_params)

    extra_cfg = {"arch": arch, "architecture": cfg, "quant_mode": args.quant_mode, "vocab_file": vocab_path.name}
    if is_v4:
        extra_cfg["input_mode"] = "rich_accent_v4"
        extra_cfg["crf"] = crf_params
    schema_cfg = export_schema_config(
        vocab_size=tokenizer.vocab_size,
        max_seq_len=max_seq_len,
        confidence_threshold=DEFAULT_CONFIDENCE_THRESHOLD,
        extra=extra_cfg,
    )
    (out / "model_config.json").write_text(json.dumps(schema_cfg, indent=2, ensure_ascii=False), encoding="utf-8")

    report = {
        "arch": arch,
        "sizes": {
            "fp32_mb": round(fp32_path.stat().st_size / 1_000_000, 3),
            "int8_mb": round(int8_path.stat().st_size / 1_000_000, 3),
            "vocab_kb": round(vocab_path.stat().st_size / 1_000, 1),
        },
        "test_fp32": fp32_test,
        "test_int8": int8_test,
        "gold_fp32": fp32_gold,
        "gold_int8": int8_gold,
        "latency": {"fp32_t1": lat_fp32_t1, "int8_t1": lat_int8_t1, "int8_t2": lat_int8_t2},
        "demo_int8": demos,
    }
    (out / "benchmark_report.json").write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding="utf-8")
    print(json.dumps(report["sizes"], indent=2), flush=True)
    print("TEST FP32:", fp32_test, flush=True)
    print("TEST INT8:", int8_test, flush=True)
    print("GOLD FP32:", fp32_gold, flush=True)
    print("GOLD INT8:", int8_gold, flush=True)
    print("LATENCY:", report["latency"], flush=True)
    print("=== DEMO INT8 ===", flush=True)
    for d in demos:
        print(
            f"  [{d['intent']}/{d['category']}/near={d['prefer_nearby']}/conf={d['confidence']}] "
            f"{d['raw_query']} => poi='{d['poi_name']}' house='{d['house_number']}' "
            f"street='{d['street']}' admin='{d['admin_area']}' fts='{d['fts_keywords']}'",
            flush=True,
        )


if __name__ == "__main__":
    main()
