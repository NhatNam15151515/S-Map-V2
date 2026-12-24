"""Unit tests for pure-Python Query NLU core (CI-safe without ML dependencies)."""

import json
import random
import sqlite3
import sys
import tempfile
import unittest
from pathlib import Path

PIPELINE_DIR = Path(__file__).resolve().parent
if str(PIPELINE_DIR) not in sys.path:
    sys.path.insert(0, str(PIPELINE_DIR))

from query_nlu.dataset_gen import (
    _filter_clean_legacy,
    _format_nearby_admin_variant,
    generate_dataset,
    map_category,
    sanitize_poi_name,
)
from query_nlu.normalizer import compute_word_feature_bits, normalize_query_rich, normalize_query_words, strip_vietnamese_diacritics
from query_nlu.postprocess import decode_prediction, extract_entities, repair_bio_sequence, viterbi_decode
from query_nlu.schema import (
    CATEGORIES,
    CATEGORY_TO_ID,
    INTENTS,
    INTENT_TO_ID,
    SLOT_LABELS,
    SLOT_TO_ID,
    SPECIAL_TOKENS,
)
from query_nlu.wordpiece import WordPieceTokenizer

try:
    import torch  # noqa: F401
    HAS_TORCH = True
except ImportError:
    HAS_TORCH = False


class TestQueryNluNormalizer(unittest.TestCase):
    def test_strip_vietnamese_diacritics(self):
        self.assertEqual(
            strip_vietnamese_diacritics("  Chỉ đường tới ĐƯỜNG Số 10! "),
            "chi duong toi duong so 10!",
        )

    def test_spoken_alley_and_multi_level(self):
        self.assertEqual(
            normalize_query_words("185 xuyệt 12 ni sư huỳnh liên"),
            ["185/12", "ni", "su", "huynh", "lien"],
        )
        self.assertEqual(
            normalize_query_words("185 set 12 xet 4 hoang van thu"),
            ["185/12/4", "hoang", "van", "thu"],
        )

    def test_v41_sec_northern_alley_and_two_letter_house(self):
        self.assertEqual(
            normalize_query_words("231 sẹc 15 sẹc 10 Điện Biên Phủ"),
            ["231/15/10", "dien", "bien", "phu"],
        )
        self.assertEqual(
            normalize_query_rich("231 sẹc 15 sẹc 10 Điện Biên Phủ")[:2],
            (["231/15/10", "dien", "bien", "phu"], ["231/15/10", "điện", "biên", "phủ"]),
        )
        self.assertEqual(
            normalize_query_words("ngõ 6 ngách 12 Điện Biên Phủ"),
            ["6/12", "dien", "bien", "phu"],
        )
        self.assertEqual(
            normalize_query_rich("ngõ 6 ngách 12 Điện Biên Phủ")[:2],
            (["6/12", "dien", "bien", "phu"], ["6/12", "điện", "biên", "phủ"]),
        )
        self.assertEqual(
            normalize_query_words("ngõ 6 ngách 12 hẻm 3 Cầu Giấy"),
            ["6/12/3", "cau", "giay"],
        )
        self.assertEqual(
            normalize_query_rich("ngõ 6 ngách 12 hẻm 3 Cầu Giấy")[:2],
            (["6/12/3", "cau", "giay"], ["6/12/3", "cầu", "giấy"]),
        )
        # Do NOT collapse street alley reference after plain house number.
        self.assertEqual(
            normalize_query_words("12 hẻm 47 Lý Sơn"),
            ["12", "hem", "47", "ly", "son"],
        )
        self.assertEqual(
            normalize_query_rich("12 hẻm 47 Lý Sơn")[:2],
            (["12", "hem", "47", "ly", "son"], ["12", "hẻm", "47", "lý", "sơn"]),
        )
        # Preserve 2-letter house suffix with slash.
        self.assertEqual(
            normalize_query_words("số nhà 80BA/2 Hai Bà Trưng"),
            ["so", "nha", "80ba/2", "hai", "ba", "trung"],
        )
        self.assertEqual(
            normalize_query_rich("số nhà 80BA/2 Hai Bà Trưng")[:2],
            (["so", "nha", "80ba/2", "hai", "ba", "trung"], ["số", "nhà", "80ba/2", "hai", "bà", "trưng"]),
        )

    def test_dotted_abbreviations_and_punctuation(self):
        self.assertEqual(
            normalize_query_words("68 Đường số 10, Bình Tân, TP.HCM"),
            ["68", "duong", "so", "10", "binh", "tan", "tp", "hcm"],
        )
        self.assertEqual(
            normalize_query_words("260c pasteur, q.3 / p.vo thi sau"),
            ["260c", "pasteur", "q", "3", "p", "vo", "thi", "sau"],
        )


class TestWordPieceTokenizer(unittest.TestCase):
    def test_greedy_subwords_and_word_ids(self):
        vocab = {tok: i for i, tok in enumerate((*SPECIAL_TOKENS, "pho", "hoa", "ng", "##uy", "##en"))}
        tok = WordPieceTokenizer(vocab)
        ids, mask, word_ids = tok.encode_words(["pho", "nguyen", "xyz"], max_seq_len=12)
        self.assertEqual(ids[0], 2)  # [CLS]
        self.assertEqual(ids[-1], 3)  # [SEP]
        self.assertEqual(len(ids), len(mask))
        self.assertEqual(len(ids), len(word_ids))
        self.assertEqual(word_ids, [-1, 0, 1, 1, 1, 2, -1])
        self.assertEqual(ids[5], 1)  # [UNK] for xyz

    def test_truncation(self):
        vocab = {tok: i for i, tok in enumerate((*SPECIAL_TOKENS, "a"))}
        tok = WordPieceTokenizer(vocab)
        ids, mask, word_ids = tok.encode_words(["a"] * 10, max_seq_len=6, pad_to_max=True)
        self.assertEqual(len(ids), 6)
        self.assertEqual(ids[-1], 3)
        self.assertEqual(sum(mask), 6)
        self.assertEqual(word_ids[0], -1)
        self.assertEqual(word_ids[-1], -1)


class TestPostprocess(unittest.TestCase):
    def test_bio_repair_and_entity_extraction(self):
        repaired = repair_bio_sequence(["I-POI", "I-POI", "O", "I-ADMIN", "I-STREET"])
        self.assertEqual(repaired, ["B-POI", "I-POI", "O", "B-ADMIN", "B-STREET"])
        spans = extract_entities(["a", "b", "c", "d", "e"], repaired)
        self.assertEqual(spans, [("POI", 0, 2), ("ADMIN", 3, 4), ("STREET", 4, 5)])

    def test_decode_nearby_category_excludes_synonym_from_fts(self):
        words = ["chi", "duong", "cay", "xang", "gan", "day"]
        word_ids = [-1, 0, 1, 2, 3, 4, 5, -1]
        slot_tags = ["O", "O", "O", "B-CAT", "I-CAT", "B-MOD", "I-MOD", "O"]
        slot_logits = [[5.0 if i == SLOT_TO_ID[t] else -5.0 for i in range(len(SLOT_LABELS))] for t in slot_tags]
        intent_logits = [5.0 if i == INTENT_TO_ID["NEARBY_CATEGORY"] else -5.0 for i in range(len(INTENTS))]
        cat_logits = [5.0 if i == CATEGORY_TO_ID["gas"] else -5.0 for i in range(len(CATEGORIES))]
        plan = decode_prediction(
            raw_query="chỉ đường cây xăng gần đây",
            words=words,
            word_ids=word_ids,
            intent_logits=intent_logits,
            category_logits=cat_logits,
            near_me_logit=4.0,
            slot_logits=slot_logits,
        )
        self.assertEqual(plan.intent, "NEARBY_CATEGORY")
        self.assertEqual(plan.category, "gas")
        self.assertTrue(plan.prefer_nearby)
        self.assertEqual(plan.fts_keywords, "")
        self.assertFalse(plan.fallback_recommended)

    def test_low_confidence_triggers_fallback(self):
        plan = decode_prediction(
            raw_query="abc xyz",
            words=["abc", "xyz"],
            word_ids=[-1, 0, 1, -1],
            intent_logits=[0.1, 0.0, 0.0, 0.0],
            category_logits=[0.0] * len(CATEGORIES),
            near_me_logit=-2.0,
            slot_logits=[[0.0] * len(SLOT_LABELS) for _ in range(4)],
            confidence_threshold=0.65,
        )
        self.assertTrue(plan.fallback_recommended)


class TestDatasetGenAndGoldEval(unittest.TestCase):
    def test_gold_eval_schema_and_alignment(self):
        gold_path = PIPELINE_DIR / "query_nlu" / "gold_eval.json"
        records = json.loads(gold_path.read_text(encoding="utf-8"))
        self.assertGreaterEqual(len(records), 50)
        seen_intents = set()
        for idx, rec in enumerate(records):
            self.assertIn(rec["intent"], INTENTS, f"row {idx}")
            self.assertIn(rec["category"], CATEGORIES, f"row {idx}")
            self.assertIn(rec["near_me"], (0, 1), f"row {idx}")
            expected_words = normalize_query_words(rec["raw"])
            self.assertEqual(rec["words"], expected_words, f"row {idx}: {rec['raw']}")
            self.assertEqual(len(rec["words"]), len(rec["slots"]), f"row {idx}: {rec['raw']}")
            for tag in rec["slots"]:
                self.assertIn(tag, SLOT_LABELS, f"row {idx}")
            self.assertEqual(rec["slots"], repair_bio_sequence(rec["slots"]), f"row {idx}: invalid BIO")
            seen_intents.add(rec["intent"])
        self.assertEqual(seen_intents, set(INTENTS))

    def test_dataset_gen_from_temp_v11_db(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            db_path = tmp_dir / "poi.db"
            con = sqlite3.connect(db_path)
            try:
                con.executescript(
                    """
                    CREATE TABLE legacy_area(id INTEGER PRIMARY KEY, names TEXT);
                    CREATE TABLE poi_display(
                        name TEXT, category TEXT, housenumber TEXT, house_no TEXT,
                        street TEXT, ward TEXT, district TEXT, province TEXT,
                        prominence INTEGER, legacy_id INTEGER
                    );
                    INSERT INTO legacy_area VALUES (1, 'Bình Trị Đông A|Quận Bình Tân');
                    INSERT INTO poi_display VALUES
                        ('Phở Hòa', 'food', '260C', '260C', 'Pasteur', 'Phường Võ Thị Sáu', 'Quận 3', 'Thành phố Hồ Chí Minh', 100, 1),
                        ('Highlands Coffee', 'coffee', '12', '12', 'Nguyễn Huệ', 'Phường Bến Thành', 'Quận 1', 'Thành phố Hồ Chí Minh', 95, 1),
                        ('Bệnh viện Chợ Rẫy', 'hospital', '201B', '201B', 'Nguyễn Chí Thanh', 'Phường 12', 'Quận 5', 'Thành phố Hồ Chí Minh', 90, 1),
                        ('Khách sạn Dalat', 'hotel', '18', '18', 'Trần Phú', 'Phường Xuân Hương', 'Thành phố Đà Lạt', 'Tỉnh Lâm Đồng', 80, NULL),
                        ('Cửa hàng ABC', 'shop', '68', '68', 'Đường số 10', 'Phường Bình Tân', 'Quận Bình Tân', 'Thành phố Hồ Chí Minh', 70, 1),
                        ('Cây xăng Số 5', 'gas', '49', '49', 'Lê Lợi', 'Phường Bến Thành', 'Quận 1', 'Thành phố Hồ Chí Minh', 75, NULL);
                    """
                )
                con.commit()
            finally:
                con.close()

            out_dir = tmp_dir / "out"
            summary = generate_dataset(None, db_path, out_dir, num_samples=120, seed=42)
            self.assertEqual(sum(summary["counts"].values()), 120)
            train_lines = (out_dir / "train.jsonl").read_text(encoding="utf-8").splitlines()
            intents_seen = set()
            for line in train_lines:
                rec = json.loads(line)
                self.assertEqual(len(rec["words"]), len(rec["slots"]))
                self.assertEqual(rec["words"], normalize_query_words(rec["raw"]))
                self.assertEqual(rec["slots"], repair_bio_sequence(rec["slots"]))
                intents_seen.add(rec["intent"])
            self.assertEqual(intents_seen, set(INTENTS))

    def test_sanitize_poi_name_legacy_and_map_category(self):
        self.assertEqual(
            sanitize_poi_name("Cà Phê Ông Bầu - Quận 8", district="Quận 8"),
            "Cà Phê Ông Bầu",
        )
        self.assertEqual(
            sanitize_poi_name("Highlands Coffee 565 Tỉnh Lộ 10", street="Tỉnh Lộ 10"),
            "",
        )
        self.assertEqual(
            sanitize_poi_name("Phòng Khám Đa Khoa Bình Tân", district="Quận Bình Tân"),
            "",
        )
        self.assertEqual(sanitize_poi_name("Trà Sữa"), "")
        self.assertEqual(sanitize_poi_name("Homestay"), "")
        self.assertEqual(sanitize_poi_name("Bệnh viện 115"), "Bệnh viện 115")
        self.assertEqual(sanitize_poi_name("Bệnh viện 115", house="527"), "Bệnh viện 115")
        self.assertEqual(sanitize_poi_name("Highlands Coffee 12 Nguyễn Huệ", house="12"), "")

        ward_terse = _format_nearby_admin_variant("Phường Bạch Mai", "", "", (), random.Random(1), terse=True)
        self.assertTrue(
            ward_terse.startswith(("Phường ", "p.", "p ")),
            f"expected prefixed ward, got {ward_terse!r}",
        )

        cleaned = _filter_clean_legacy(
            "Quận 3|Phan Chu Trinh|Tỉnh Bình Thuận|Trần Phú|Đà Lạt",
            {"da lat", "ho chi minh"},
        )
        self.assertEqual(cleaned, ("Quận 3", "Tỉnh Bình Thuận", "Đà Lạt"))

        self.assertEqual(map_category("shop", "Highlands Coffee"), "coffee")
        self.assertEqual(map_category("place", "Nhà thuốc Long Châu"), "hospital")
        self.assertEqual(map_category("shop", "Vietcombank Chi nhánh 1"), "atm")

    def test_normalize_query_rich_matches_gold_and_commas(self):
        gold_path = PIPELINE_DIR / "query_nlu" / "gold_eval.json"
        records = json.loads(gold_path.read_text(encoding="utf-8"))
        for idx, rec in enumerate(records):
            ascii_w, display_w, comma_b = normalize_query_rich(rec["raw"])
            self.assertEqual(ascii_w, rec["words"], f"row {idx}: {rec['raw']}")
            self.assertEqual(len(display_w), len(ascii_w))
            self.assertEqual(len(comma_b), len(ascii_w))

        a_w, d_w, c_b = normalize_query_rich("55 Đường Thắng Nhì, Thắng Hải, Hàm Tân, Bình Thuận")
        self.assertEqual(d_w, ["55", "đường", "thắng", "nhì", "thắng", "hải", "hàm", "tân", "bình", "thuận"])
        self.assertEqual(c_b, [0, 0, 0, 0, 1, 0, 1, 0, 1, 0])

        a2, d2, c2 = normalize_query_rich("185 xuyệt 12 ni sư huỳnh liên")
        self.assertEqual(a2, ["185/12", "ni", "su", "huynh", "lien"])
        self.assertEqual(d2, ["185/12", "ni", "sư", "huỳnh", "liên"])
        self.assertEqual(c2, [0, 0, 0, 0, 0])

    def test_word_feature_bits_and_viterbi_matches_bruteforce(self):
        import itertools

        a_w, d_w, c_b = normalize_query_rich("185/12 đường số 10, q3 260c")
        bits = compute_word_feature_bits(a_w, d_w, c_b)
        self.assertEqual(bits[0] & 4, 4)    # alley slash house
        self.assertEqual(bits[1] & 32, 32)  # duong
        self.assertEqual(bits[1] & 64, 64)  # has diacritics
        self.assertEqual(bits[3] & 2, 2)    # digits "10"
        self.assertEqual(bits[4] & 1, 1)    # comma before "q3"
        self.assertEqual(bits[4] & 16, 16)  # admin "q3"
        self.assertEqual(bits[5] & 8, 8)    # alnum house "260c"

        # Verify Viterbi matches exhaustive brute-force over all 13^3 paths.
        n_tags = len(SLOT_LABELS)
        rng = random.Random(7)
        emissions = [[rng.uniform(-2, 2) for _ in range(n_tags)] for _ in range(3)]
        transitions = [[rng.uniform(-1, 1) for _ in range(n_tags)] for _ in range(n_tags)]
        starts = [rng.uniform(-1, 1) for _ in range(n_tags)]
        ends = [rng.uniform(-1, 1) for _ in range(n_tags)]

        got = viterbi_decode(emissions, transitions, starts, ends)
        best_score = float("-inf")
        best_path: list[int] = []
        for path in itertools.product(range(n_tags), repeat=3):
            score = (
                starts[path[0]] + emissions[0][path[0]]
                + transitions[path[0]][path[1]] + emissions[1][path[1]]
                + transitions[path[1]][path[2]] + emissions[2][path[2]]
                + ends[path[2]]
            )
            if score > best_score:
                best_score = score
                best_path = list(path)
        self.assertEqual(got, best_path)

    @unittest.skipUnless(HAS_TORCH, "torch not installed")
    def test_v4_model_and_crf_forward(self):
        import torch
        from query_nlu.model import QueryNluV4Model

        model = QueryNluV4Model(
            vocab_size=64, max_seq_len=16, d_model=48, n_heads=4, n_layers=2, d_ff=96
        )
        inp = torch.randint(0, 64, (2, 8))
        mask = torch.ones((2, 8), dtype=torch.long)
        feat = torch.randint(0, 256, (2, 8))
        i_log, c_log, n_log, s_log = model(inp, mask, feat)
        self.assertEqual(tuple(i_log.shape), (2, len(INTENTS)))
        self.assertEqual(tuple(c_log.shape), (2, len(CATEGORIES)))
        self.assertEqual(tuple(n_log.shape), (2,))
        self.assertEqual(tuple(s_log.shape), (2, 8, len(SLOT_LABELS)))

        tags = torch.randint(0, len(SLOT_LABELS), (2, 5))
        w_mask = torch.tensor([[1, 1, 1, 1, 1], [1, 1, 1, 0, 0]], dtype=torch.bool)
        loss = model.crf.neg_log_likelihood(s_log[:, 1:6, :], tags, w_mask)
        self.assertTrue(torch.isfinite(loss).item())
        self.assertGreaterEqual(loss.item(), 0.0)
        loss.backward()

    @unittest.skipUnless(HAS_TORCH, "torch not installed")
    def test_tiny_model_forward_shapes(self):
        import torch
        from query_nlu.model import TinyQueryNluModel

        model = TinyQueryNluModel(vocab_size=64, max_seq_len=16, d_model=32, n_heads=4, n_layers=1, d_ff=64)
        inp = torch.randint(0, 64, (2, 8))
        mask = torch.ones((2, 8), dtype=torch.long)
        i_log, c_log, n_log, s_log = model(inp, mask)
        self.assertEqual(tuple(i_log.shape), (2, len(INTENTS)))
        self.assertEqual(tuple(c_log.shape), (2, len(CATEGORIES)))
        self.assertEqual(tuple(n_log.shape), (2,))
        self.assertEqual(tuple(s_log.shape), (2, 8, len(SLOT_LABELS)))


if __name__ == "__main__":
    unittest.main()
