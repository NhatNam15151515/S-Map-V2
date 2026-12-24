"""Tiny on-device Vietnamese Query NLU package (pure stdlib core)."""

from .normalizer import normalize_query_words, strip_vietnamese_diacritics
from .postprocess import decode_prediction, extract_entities
from .schema import (
    CATEGORIES,
    DEFAULT_CONFIDENCE_THRESHOLD,
    DEFAULT_MAX_SEQ_LEN,
    INTENTS,
    SLOT_LABELS,
    SPECIAL_TOKENS,
    StructuredSearchPlan,
)

__all__ = [
    "CATEGORIES",
    "DEFAULT_CONFIDENCE_THRESHOLD",
    "DEFAULT_MAX_SEQ_LEN",
    "INTENTS",
    "SLOT_LABELS",
    "SPECIAL_TOKENS",
    "StructuredSearchPlan",
    "decode_prediction",
    "extract_entities",
    "normalize_query_words",
    "strip_vietnamese_diacritics",
]
