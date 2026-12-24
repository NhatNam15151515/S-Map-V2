"""Deterministic Vietnamese query normalizer aligned with Android ASCII search."""

import re
import unicodedata

from .schema import DEFAULT_MAX_WORDS

_MULTI_SPACE_RE = re.compile(r"\s+")
_NORTHERN_ALLEY_RE = re.compile(
    r"\b(?:ngo|hem)\s+(\d+[a-z]{0,2})\s+(?:ngach|hem)\s+(\d+[a-z]{0,2})\b"
)
_SUB_ALLEY_CONT_RE = re.compile(
    r"\b(\d+[a-z]{0,2}/\d+[a-z]{0,2}(?:/\d+[a-z]{0,2})*)\s+(?:ngach|hem)\s+(\d+[a-z]{0,2})\b"
)
_NORTHERN_ALLEY_RICH_RE = re.compile(
    r"(?<!\w)(?:ngõ|ngo|hẻm|hem)\s+(\d+[a-z]{0,2})\s+(?:ngách|ngach|hẻm|hem)\s+(\d+[a-z]{0,2})(?!\w)"
)
_SUB_ALLEY_CONT_RICH_RE = re.compile(
    r"(?<!\w)(\d+[a-z]{0,2}/\d+[a-z]{0,2}(?:/\d+[a-z]{0,2})*)\s+(?:ngách|ngach|hẻm|hem)\s+(\d+[a-z]{0,2})(?!\w)"
)
_SPOKEN_ALLEY_RE = re.compile(
    r"\b(\d+[a-z]{0,2}(?:/\d+[a-z]{0,2})*)\s+(?:xuyet|xet|set|sec|xec|gach\s+cheo|slash)\s+(\d+[a-z]{0,2})\b"
)
_SPOKEN_ALLEY_RICH_RE = re.compile(
    r"(?<!\w)(\d+[a-z]{0,2}(?:/\d+[a-z]{0,2})*)\s+(?:xuyệt|xuyet|xẹt|xet|sẹt|set|sẹc|sec|xẹc|xec|gạch\s+chéo|gach\s+cheo|slash)\s+(\d+[a-z]{0,2})(?!\w)"
)
_ABBR_DOT_BETWEEN_RE = re.compile(r"([a-z0-9])\.(?=[a-z0-9])")
_ABBR_DOT_RICH_RE = re.compile(r"([^\W_])\.(?=[^\W_])")
_SPACED_SLASH_RE = re.compile(r"(\d+[a-z]{0,2})\s*/\s*(\d+[a-z]{0,2})")
_NON_WORD_RE = re.compile(r"[^a-z0-9/\s]+")
_NON_WORD_RICH_RE = re.compile(r"[^\w/,;\s]+")
_NON_HOUSE_SLASH_RE = re.compile(r"(?<![a-z0-9])/|/(?![0-9])")
_NON_HOUSE_SLASH_RICH_RE = re.compile(r"(?<!\w)/|/(?![0-9])")
_HOUSE_TOKEN_RE = re.compile(r"^\d+[a-z]{0,2}(?:/\d+[a-z]{0,2})*$")
_ADMIN_WORDS: frozenset[str] = frozenset(
    {"quan", "q", "phuong", "p", "huyen", "h", "xa", "tp", "tphcm", "tinh", "tx", "tt"}
)
_ADMIN_CODE_RE = re.compile(r"^[qp]\d+$")
_STREET_WORDS: frozenset[str] = frozenset(
    {"duong", "pho", "hem", "ngo", "ql", "tl", "dt", "dai", "lo", "quoc"}
)
_STREET_CODE_RE = re.compile(r"^d\d+[a-z]?$")


def strip_vietnamese_diacritics(text: str) -> str:
    """Match Android PoiContributionOverlayHelper.stripVietnameseDiacritics."""
    if not text:
        return ""
    replaced = text.replace("đ", "d").replace("Đ", "D")
    decomposed = unicodedata.normalize("NFD", replaced)
    stripped = "".join(ch for ch in decomposed if unicodedata.category(ch) != "Mn")
    return _MULTI_SPACE_RE.sub(" ", stripped.lower()).strip()


def normalize_query_words(raw_query: str, max_words: int = DEFAULT_MAX_WORDS) -> list[str]:
    """Normalize Vietnamese typed or voice query into clean ASCII word tokens."""
    text = strip_vietnamese_diacritics(raw_query)
    if not text:
        return []

    # Expand dotted abbreviations such as "tp.hcm" -> "tp hcm", "q.1" -> "q 1".
    text = _ABBR_DOT_BETWEEN_RE.sub(r"\1 ", text)
    # Remove remaining punctuation while preserving "/" for alley house numbers.
    text = _NON_WORD_RE.sub(" ", text)
    text = _MULTI_SPACE_RE.sub(" ", text).strip()

    # Collapse northern nested alleys ("ngo 6 ngach 12 hem 3" -> "6/12/3") without collapsing "12 hem 47".
    text = _NORTHERN_ALLEY_RE.sub(r"\1/\2", text)
    while True:
        updated = _SUB_ALLEY_CONT_RE.sub(r"\1/\2", text)
        if updated == text:
            break
        text = updated

    # Collapse spoken alley separators iteratively ("185 xuyet 12 xuyet 4" -> "185/12/4").
    while True:
        updated = _SPOKEN_ALLEY_RE.sub(r"\1/\2", text)
        if updated == text:
            break
        text = updated

    # Normalize spaces around "/" inside house numbers ("185 / 12" -> "185/12").
    while True:
        updated = _SPACED_SLASH_RE.sub(r"\1/\2", text)
        if updated == text:
            break
        text = updated

    # Drop slashes that are not part of a house-number alley pattern.
    text = _NON_HOUSE_SLASH_RE.sub(" ", text)
    words = [tok for tok in text.split() if tok]
    cleaned: list[str] = []
    for tok in words:
        if "/" in tok and not _HOUSE_TOKEN_RE.match(tok):
            cleaned.extend(part for part in tok.split("/") if part)
        else:
            cleaned.append(tok)
    return cleaned[:max_words]


def normalize_query_rich(
    raw_query: str,
    max_words: int = DEFAULT_MAX_WORDS,
) -> tuple[list[str], list[str], list[int]]:
    """Return aligned (ascii_words, display_words, comma_before) preserving diacritics and comma boundaries."""
    expected_ascii = normalize_query_words(raw_query, max_words=max_words)
    if not expected_ascii:
        return [], [], []

    text = unicodedata.normalize("NFC", raw_query).lower()
    text = text.replace("_", " ")
    text = _ABBR_DOT_RICH_RE.sub(r"\1 ", text)
    text = _NON_WORD_RICH_RE.sub(" ", text)
    text = text.replace(",", " , ").replace(";", " , ")
    text = _MULTI_SPACE_RE.sub(" ", text).strip()

    text = _NORTHERN_ALLEY_RICH_RE.sub(r"\1/\2", text)
    while True:
        updated = _SUB_ALLEY_CONT_RICH_RE.sub(r"\1/\2", text)
        if updated == text:
            break
        text = updated

    while True:
        updated = _SPOKEN_ALLEY_RICH_RE.sub(r"\1/\2", text)
        if updated == text:
            break
        text = updated

    while True:
        updated = _SPACED_SLASH_RE.sub(r"\1/\2", text)
        if updated == text:
            break
        text = updated

    text = _NON_HOUSE_SLASH_RICH_RE.sub(" ", text)

    ascii_words: list[str] = []
    display_words: list[str] = []
    comma_before: list[int] = []
    pending_comma = 0

    for tok in text.split():
        if tok == ",":
            if display_words:
                pending_comma = 1
            continue
        if "/" in tok and not _HOUSE_TOKEN_RE.match(strip_vietnamese_diacritics(tok)):
            parts = [p for p in tok.split("/") if p]
        else:
            parts = [tok]
        for part in parts:
            a_tok = strip_vietnamese_diacritics(part)
            if not a_tok:
                continue
            ascii_words.append(a_tok)
            display_words.append(part)
            comma_before.append(pending_comma)
            pending_comma = 0

    ascii_words = ascii_words[:max_words]
    display_words = display_words[:max_words]
    comma_before = comma_before[:max_words]
    if ascii_words != expected_ascii:
        return expected_ascii, list(expected_ascii), [0] * len(expected_ascii)
    return ascii_words, display_words, comma_before


def compute_word_feature_bits(
    ascii_words: list[str],
    display_words: list[str],
    comma_before: list[int],
) -> list[int]:
    """Compute 7-bit word morphology mask (0..127); bit 7 (128) is reserved for is_first_subword."""
    bits_list: list[int] = []
    for a_tok, d_tok, has_comma in zip(ascii_words, display_words, comma_before):
        bits = 0
        if has_comma:
            bits |= 1
        if a_tok.isdigit():
            bits |= 2
        if "/" in a_tok and _HOUSE_TOKEN_RE.match(a_tok):
            bits |= 4
        if "/" not in a_tok and any(ch.isdigit() for ch in a_tok) and any(ch.isalpha() for ch in a_tok):
            bits |= 8
        if a_tok in _ADMIN_WORDS or _ADMIN_CODE_RE.match(a_tok):
            bits |= 16
        if a_tok in _STREET_WORDS or _STREET_CODE_RE.match(a_tok):
            bits |= 32
        if d_tok != a_tok:
            bits |= 64
        bits_list.append(bits)
    return bits_list
