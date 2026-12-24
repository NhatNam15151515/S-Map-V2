"""Pure-Python WordPiece inference tokenizer plus optional HF trainer wrapper."""

from pathlib import Path
from typing import Iterable

from .schema import CLS_ID, DEFAULT_MAX_SEQ_LEN, PAD_ID, SEP_ID, SPECIAL_TOKENS, UNK_ID


class WordPieceTokenizer:
    """Greedy longest-match WordPiece tokenizer portable 1-1 to Kotlin."""

    def __init__(self, vocab: dict[str, int], max_input_chars_per_word: int = 64) -> None:
        self.vocab = vocab
        self.id_to_token = [""] * len(vocab)
        for token, idx in vocab.items():
            if 0 <= idx < len(self.id_to_token):
                self.id_to_token[idx] = token
        self.max_input_chars_per_word = max_input_chars_per_word

    @property
    def vocab_size(self) -> int:
        return len(self.vocab)

    @classmethod
    def from_file(cls, vocab_path: str | Path) -> "WordPieceTokenizer":
        lines = Path(vocab_path).read_text(encoding="utf-8").splitlines()
        vocab = {token: idx for idx, token in enumerate(lines) if token != ""}
        for expected_id, special in enumerate(SPECIAL_TOKENS):
            if vocab.get(special) != expected_id:
                raise ValueError(f"Expected special token {special} at id {expected_id}, got {vocab.get(special)}")
        return cls(vocab)

    def tokenize_word(self, word: str) -> list[int]:
        if not word:
            return []
        if len(word) > self.max_input_chars_per_word:
            return [UNK_ID]
        direct = self.vocab.get(word)
        if direct is not None:
            return [direct]

        sub_ids: list[int] = []
        start = 0
        length = len(word)
        while start < length:
            end = length
            matched_id: int | None = None
            while end > start:
                piece = word[start:end] if start == 0 else "##" + word[start:end]
                candidate = self.vocab.get(piece)
                if candidate is not None:
                    matched_id = candidate
                    break
                end -= 1
            if matched_id is None:
                return [UNK_ID]
            sub_ids.append(matched_id)
            start = end
        return sub_ids

    def encode_words(
        self,
        words: list[str],
        max_seq_len: int = DEFAULT_MAX_SEQ_LEN,
        pad_to_max: bool = False,
    ) -> tuple[list[int], list[int], list[int]]:
        """Encode pre-normalized words into (input_ids, attention_mask, word_ids)."""
        input_ids: list[int] = [CLS_ID]
        word_ids: list[int] = [-1]
        limit = max_seq_len - 1  # reserve [SEP]

        for word_idx, word in enumerate(words):
            pieces = self.tokenize_word(word)
            if not pieces:
                continue
            if len(input_ids) + len(pieces) > limit:
                remaining = limit - len(input_ids)
                if remaining <= 0:
                    break
                pieces = pieces[:remaining]
            input_ids.extend(pieces)
            word_ids.extend([word_idx] * len(pieces))

        input_ids.append(SEP_ID)
        word_ids.append(-1)
        attention_mask = [1] * len(input_ids)

        if pad_to_max and len(input_ids) < max_seq_len:
            pad_count = max_seq_len - len(input_ids)
            input_ids.extend([PAD_ID] * pad_count)
            attention_mask.extend([0] * pad_count)
            word_ids.extend([-1] * pad_count)

        return input_ids, attention_mask, word_ids

    def encode_words_with_features(
        self,
        display_words: list[str],
        word_feat_bits: list[int],
        max_seq_len: int = DEFAULT_MAX_SEQ_LEN,
        pad_to_max: bool = False,
    ) -> tuple[list[int], list[int], list[int], list[int]]:
        """Encode words with 8-bit morphology features (bit 7 = is_first_subword)."""
        input_ids: list[int] = [CLS_ID]
        word_ids: list[int] = [-1]
        feat_ids: list[int] = [0]
        limit = max_seq_len - 1

        for word_idx, word in enumerate(display_words):
            pieces = self.tokenize_word(word)
            if not pieces:
                continue
            if len(input_ids) + len(pieces) > limit:
                remaining = limit - len(input_ids)
                if remaining <= 0:
                    break
                pieces = pieces[:remaining]
            base_bits = word_feat_bits[word_idx] & 127 if word_idx < len(word_feat_bits) else 0
            for piece_idx, piece_id in enumerate(pieces):
                input_ids.append(piece_id)
                word_ids.append(word_idx)
                feat_ids.append(base_bits | 128 if piece_idx == 0 else base_bits)

        input_ids.append(SEP_ID)
        word_ids.append(-1)
        feat_ids.append(0)
        attention_mask = [1] * len(input_ids)

        if pad_to_max and len(input_ids) < max_seq_len:
            pad_count = max_seq_len - len(input_ids)
            input_ids.extend([PAD_ID] * pad_count)
            attention_mask.extend([0] * pad_count)
            word_ids.extend([-1] * pad_count)
            feat_ids.extend([0] * pad_count)

        return input_ids, attention_mask, word_ids, feat_ids


def train_wordpiece_vocab(
    texts: Iterable[str],
    output_vocab_path: str | Path,
    vocab_size: int = 8192,
    min_frequency: int = 2,
) -> int:
    """Train a WordPiece vocab on ASCII normalized Vietnamese map queries."""
    from tokenizers import Tokenizer
    from tokenizers.models import WordPiece
    from tokenizers.pre_tokenizers import WhitespaceSplit
    from tokenizers.trainers import WordPieceTrainer

    tokenizer = Tokenizer(WordPiece(unk_token="[UNK]"))
    tokenizer.pre_tokenizer = WhitespaceSplit()
    trainer = WordPieceTrainer(
        vocab_size=vocab_size,
        min_frequency=min_frequency,
        special_tokens=list(SPECIAL_TOKENS),
        continuing_subword_prefix="##",
    )
    tokenizer.train_from_iterator(texts, trainer=trainer)
    raw_vocab = tokenizer.get_vocab()
    ordered = sorted(raw_vocab.items(), key=lambda pair: pair[1])
    tokens = [tok for tok, _ in ordered]
    for expected_id, special in enumerate(SPECIAL_TOKENS):
        if len(tokens) <= expected_id or tokens[expected_id] != special:
            raise RuntimeError(f"Special token {special} not aligned at id {expected_id}")

    out_path = Path(output_vocab_path)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text("\n".join(tokens) + "\n", encoding="utf-8")
    return len(tokens)
