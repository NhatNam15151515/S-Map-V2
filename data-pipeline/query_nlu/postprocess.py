"""Pure-Python decoding and BIO post-processing for Query NLU logits."""

import math
from typing import Sequence

from .schema import (
    CATEGORIES,
    DEFAULT_CONFIDENCE_THRESHOLD,
    INTENTS,
    SLOT_LABELS,
    StructuredSearchPlan,
)


def softmax(logits: Sequence[float]) -> list[float]:
    if len(logits) == 0:
        return []
    peak = max(logits)
    exps = [math.exp(val - peak) for val in logits]
    total = sum(exps) or 1.0
    return [val / total for val in exps]


def sigmoid(value: float) -> float:
    if value >= 0:
        exp_neg = math.exp(-value)
        return 1.0 / (1.0 + exp_neg)
    exp_pos = math.exp(value)
    return exp_pos / (1.0 + exp_pos)


def _argmax(values: Sequence[float]) -> int:
    best_idx = 0
    best_val = values[0]
    for idx in range(1, len(values)):
        if values[idx] > best_val:
            best_val = values[idx]
            best_idx = idx
    return best_idx


def repair_bio_sequence(labels: Sequence[str]) -> list[str]:
    """Promote orphan I-X tags (after O or a different type) to B-X."""
    repaired: list[str] = []
    prev_type = ""
    for label in labels:
        if label == "O" or "-" not in label:
            repaired.append("O")
            prev_type = ""
            continue
        prefix, ent_type = label.split("-", 1)
        if prefix == "I" and prev_type != ent_type:
            repaired.append(f"B-{ent_type}")
        else:
            repaired.append(f"{prefix}-{ent_type}")
        prev_type = ent_type
    return repaired


def extract_entities(words: Sequence[str], slot_labels: Sequence[str]) -> list[tuple[str, int, int]]:
    """Return strict BIO spans as (entity_type, start_word_idx, end_word_idx_exclusive)."""
    spans: list[tuple[str, int, int]] = []
    active_type = ""
    start = 0
    limit = min(len(words), len(slot_labels))
    for idx in range(limit):
        label = slot_labels[idx]
        if label == "O" or "-" not in label:
            if active_type:
                spans.append((active_type, start, idx))
                active_type = ""
            continue
        prefix, ent_type = label.split("-", 1)
        if prefix == "B" or ent_type != active_type:
            if active_type:
                spans.append((active_type, start, idx))
            active_type = ent_type
            start = idx
    if active_type:
        spans.append((active_type, start, limit))
    return spans


def viterbi_decode(
    emissions: Sequence[Sequence[float]],
    transitions: Sequence[Sequence[float]],
    start_transitions: Sequence[float],
    end_transitions: Sequence[float],
) -> list[int]:
    """Pure-Python exact Viterbi decoding for Linear-chain CRF (portable 1-1 to Kotlin)."""
    seq_len = len(emissions)
    if seq_len == 0:
        return []
    num_tags = len(emissions[0])
    dp = [float(start_transitions[t]) + float(emissions[0][t]) for t in range(num_tags)]
    backpointers: list[list[int]] = []

    for step in range(1, seq_len):
        next_dp = [0.0] * num_tags
        bp = [0] * num_tags
        emit = emissions[step]
        for curr in range(num_tags):
            best_score = dp[0] + float(transitions[0][curr])
            best_prev = 0
            for prev in range(1, num_tags):
                score = dp[prev] + float(transitions[prev][curr])
                if score > best_score:
                    best_score = score
                    best_prev = prev
            next_dp[curr] = best_score + float(emit[curr])
            bp[curr] = best_prev
        dp = next_dp
        backpointers.append(bp)

    best_last = 0
    best_total = dp[0] + float(end_transitions[0])
    for tag in range(1, num_tags):
        total = dp[tag] + float(end_transitions[tag])
        if total > best_total:
            best_total = total
            best_last = tag

    path = [best_last]
    for bp in reversed(backpointers):
        path.append(bp[path[-1]])
    path.reverse()
    return path


def align_word_predictions(
    num_words: int,
    word_ids: Sequence[int],
    slot_logits: Sequence[Sequence[float]],
    crf_params: dict | None = None,
) -> tuple[list[str], list[float]]:
    """Take first subword prediction for each word index, with optional exact Viterbi CRF decoding."""
    labels = ["O"] * num_words
    confs = [1.0] * num_words
    if num_words == 0:
        return labels, confs

    word_emissions: list[Sequence[float] | None] = [None] * num_words
    seen: set[int] = set()
    for pos, word_idx in enumerate(word_ids):
        if word_idx < 0 or word_idx >= num_words or word_idx in seen:
            continue
        seen.add(word_idx)
        word_emissions[word_idx] = slot_logits[pos]

    if crf_params is None:
        for word_idx, logits in enumerate(word_emissions):
            if logits is None:
                continue
            probs = softmax(logits)
            best_id = _argmax(probs)
            labels[word_idx] = SLOT_LABELS[best_id]
            confs[word_idx] = probs[best_id]
        return repair_bio_sequence(labels), confs

    valid_indices = [i for i, e in enumerate(word_emissions) if e is not None]
    if valid_indices:
        em_mat = [word_emissions[i] for i in valid_indices if word_emissions[i] is not None]
        best_ids = viterbi_decode(
            em_mat,
            crf_params["transitions"],
            crf_params["start_transitions"],
            crf_params["end_transitions"],
        )
        for idx, best_id in zip(valid_indices, best_ids):
            logits = word_emissions[idx]
            assert logits is not None
            probs = softmax(logits)
            labels[idx] = SLOT_LABELS[best_id]
            confs[idx] = probs[best_id]
    return repair_bio_sequence(labels), confs


def _join_spans(words: Sequence[str], spans: Sequence[tuple[str, int, int]], ent_type: str) -> str:
    parts = [" ".join(words[start:end]) for kind, start, end in spans if kind == ent_type]
    return " ".join(part for part in parts if part).strip()


def decode_prediction(
    raw_query: str,
    words: Sequence[str],
    word_ids: Sequence[int],
    intent_logits: Sequence[float],
    category_logits: Sequence[float],
    near_me_logit: float,
    slot_logits: Sequence[Sequence[float]],
    confidence_threshold: float = DEFAULT_CONFIDENCE_THRESHOLD,
    crf_params: dict | None = None,
) -> StructuredSearchPlan:
    """Decode raw model logits into a deterministic StructuredSearchPlan."""
    intent_probs = softmax(intent_logits)
    intent_id = _argmax(intent_probs)
    intent = INTENTS[intent_id]
    intent_conf = intent_probs[intent_id]

    category_probs = softmax(category_logits)
    category_id = _argmax(category_probs)
    category = CATEGORIES[category_id]

    near_me_prob = sigmoid(float(near_me_logit))
    slot_labels, slot_confs = align_word_predictions(len(words), word_ids, slot_logits, crf_params=crf_params)
    slot_conf = (sum(slot_confs) / len(slot_confs)) if slot_confs else 1.0
    spans = extract_entities(words, slot_labels)

    poi_name = _join_spans(words, spans, "POI")
    house_number = _join_spans(words, spans, "HOUSE")
    street = _join_spans(words, spans, "STREET")
    admin_area = _join_spans(words, spans, "ADMIN")
    cat_text = _join_spans(words, spans, "CAT")
    mod_text = _join_spans(words, spans, "MOD")

    prefer_nearby = near_me_prob >= 0.5 or bool(mod_text)

    if intent == "NEARBY_CATEGORY":
        # Exclude conversational category synonyms & modifiers so R*Tree searches by category cleanly.
        fts_parts = [poi_name, street, admin_area]
    else:
        core_parts = [poi_name, house_number, street, admin_area]
        fts_parts = core_parts if any(core_parts) else [cat_text]
    fts_keywords = " ".join(part for part in fts_parts if part).strip()

    confidence = min(intent_conf, slot_conf)
    return StructuredSearchPlan(
        raw_query=raw_query,
        normalized_query=" ".join(words),
        intent=intent,
        category=category,
        prefer_nearby=prefer_nearby,
        poi_name=poi_name,
        house_number=house_number,
        street=street,
        admin_area=admin_area,
        fts_keywords=fts_keywords,
        confidence=round(confidence, 4),
        intent_confidence=round(intent_conf, 4),
        slot_confidence=round(slot_conf, 4),
        fallback_recommended=(confidence < confidence_threshold),
    )
