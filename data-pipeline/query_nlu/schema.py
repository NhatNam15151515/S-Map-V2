"""Shared label schema and output plan for S-Map V2 Query NLU."""

from dataclasses import asdict, dataclass
from typing import Any

INTENTS: tuple[str, ...] = (
    "ADDRESS",
    "POI",
    "NEARBY_CATEGORY",
    "HYBRID",
)

# Matches Android PoiCategory / SearchCategoryId keys exactly.
CATEGORIES: tuple[str, ...] = (
    "none",
    "food",
    "coffee",
    "gas",
    "atm",
    "hospital",
    "hotel",
    "other",
)

SLOT_LABELS: tuple[str, ...] = (
    "O",
    "B-POI",
    "I-POI",
    "B-HOUSE",
    "I-HOUSE",
    "B-STREET",
    "I-STREET",
    "B-ADMIN",
    "I-ADMIN",
    "B-CAT",
    "I-CAT",
    "B-MOD",
    "I-MOD",
)

SPECIAL_TOKENS: tuple[str, ...] = ("[PAD]", "[UNK]", "[CLS]", "[SEP]")
PAD_ID = 0
UNK_ID = 1
CLS_ID = 2
SEP_ID = 3

INTENT_TO_ID: dict[str, int] = {label: idx for idx, label in enumerate(INTENTS)}
CATEGORY_TO_ID: dict[str, int] = {label: idx for idx, label in enumerate(CATEGORIES)}
SLOT_TO_ID: dict[str, int] = {label: idx for idx, label in enumerate(SLOT_LABELS)}

DEFAULT_MAX_SEQ_LEN = 48
DEFAULT_MAX_WORDS = 32
DEFAULT_CONFIDENCE_THRESHOLD = 0.65
MODEL_SCHEMA_VERSION = 1


@dataclass(frozen=True)
class StructuredSearchPlan:
    raw_query: str
    normalized_query: str
    intent: str
    category: str
    prefer_nearby: bool
    poi_name: str
    house_number: str
    street: str
    admin_area: str
    fts_keywords: str
    confidence: float
    intent_confidence: float
    slot_confidence: float
    fallback_recommended: bool

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


def export_schema_config(
    *,
    vocab_size: int,
    max_seq_len: int = DEFAULT_MAX_SEQ_LEN,
    max_words: int = DEFAULT_MAX_WORDS,
    confidence_threshold: float = DEFAULT_CONFIDENCE_THRESHOLD,
    extra: dict[str, Any] | None = None,
) -> dict[str, Any]:
    config: dict[str, Any] = {
        "schema_version": MODEL_SCHEMA_VERSION,
        "vocab_size": vocab_size,
        "max_seq_len": max_seq_len,
        "max_words": max_words,
        "confidence_threshold": confidence_threshold,
        "special_tokens": list(SPECIAL_TOKENS),
        "pad_id": PAD_ID,
        "unk_id": UNK_ID,
        "cls_id": CLS_ID,
        "sep_id": SEP_ID,
        "intents": list(INTENTS),
        "categories": list(CATEGORIES),
        "slot_labels": list(SLOT_LABELS),
    }
    if extra:
        config.update(extra)
    return config
