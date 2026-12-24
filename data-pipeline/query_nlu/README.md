# S-Map V2 — Tiny Vietnamese Query NLU (ONNX INT8)

Mô hình đa nhiệm siêu nhẹ (**Tiny Encoder-only Transformer**: Joint Intent + Category + Spatial + BIO Slot Tagging) giúp chuẩn hóa câu tìm kiếm tự do tiếng Việt (có dấu, không dấu, trộn dấu, viết tắt, viết dính hành chính, hẻm/sẹc/ngõ ngách, dấu phẩy, typo, đầu ra giọng nói) thành `StructuredSearchPlan` cho `OfflineSearchService` mà **không hallucinate số nhà hay tên đường**.

## Kiến trúc hiện hành (**v4.1 — Blind-Spot Patch + Replay KD Polish**)
- **Student v4 / v4.1** (`query_nlu/model.py`):
  - **6-layer Pre-LN SwiGLU Transformer** (`d_model=192`, `n_heads=6`, `d_ff=384`, `max_seq_len=48`, `max_words=32`, **`4,767,005` params**), WordPiece `vocab_v4.txt` (**`12,288`** token).
  - **Input giàu thông tin** (`input_mode = "rich_accent_v4"` qua `normalize_query_rich` & `encode_words_with_features`): giữ dấu tiếng Việt + ranh giới dấu phẩy/chấm phẩy (`50%` không dấu / `35%` đủ dấu / `15%` trộn dấu, tỷ lệ chèn dấu phẩy `0.35`), kèm **8-bit morphology feature embedding** (`num_feat_states=256`: 7 bit đặc trưng từ + bit 7 `is_first_subword`).
  - **3 ONNX inputs**: `input_ids`, `attention_mask`, `feat_ids`.
  - **Bidirectional Intent↔Slot coupling** + **Linear-chain CRF** (huấn luyện FP32 dưới AMP, tách khỏi graph ONNX và export ma trận chuyển tiếp `crf` vào `model_config.json`, giải mã chính xác bằng **Viterbi** pure-Python ở `postprocess.py`).
- **Teacher distillation** (`query_nlu/teacher_phobert.py`):
  - Mặc định dùng **`uitnlp/visobert`** (**`98,768,093` params**, public/ungated, pretrained trên tiếng Việt đời thường & không dấu; có fallback `use_fast=False` khi thiếu `protobuf`).
  - Lý do đổi từ `vinai/phobert-base-v2`: repo `phobert-base-v2` (và `phobert-base`) đang `gated=auto` trên HuggingFace (trả HTTP `401 GatedRepoError` nếu không có `HF_TOKEN`).
- **5 bản vá chính của v4.1** (từ bài stress-test 100 câu đa dạng kiểu viết trên `v4.0`):
  1. `normalizer.py`: bổ sung `sẹc`/`sec`/`xẹc`/`xec`, hậu tố số nhà 1–2 chữ cái (`[a-z]{0,2}`, VD `80BA/2`), chuẩn hóa hẻm/ngõ miền Bắc 2–3 cấp (`ngõ 6 ngách 12` → `6/12`, `ngõ 6 ngách 12 hẻm 3` → `6/12/3`) mà **không** gộp `"12 hẻm 47 Lý Sơn"`.
  2. `dataset_gen.py`: bổ sung tiền tố `"số nhà"`, `"hẻm"`, `"ngõ"`, số nhà dẫn `0` (`026B`), `ngõ X ngách Y` và `sẹc`/`sec` trong `_augment_house` + `_pick_house_lead`.
  3. `dataset_gen.py`: bổ sung viết dính hành chính không khoảng trắng (`q<chữ>`, `p<chữ>`, `tp<chữ>`) và dạng `tx.`, `tt.`, `t `.
  4. `dataset_gen.py`: cho phép dấu phẩy trước `HOUSE` / `số` / `số nhà` trong `HYBRID` (và chặn dấu phẩy vô nghĩa giữa `HOUSE` và `STREET`).
  5. `dataset_gen.py`: thêm đảo trật tự `ADDRESS` (`<ADMIN> <HOUSE> <STREET>` và `<STREET> số|số nhà <HOUSE> <ADMIN?>`), mở rộng câu hội thoại (`cho hỏi`, `cho mình hỏi đường đi`, `tìm địa chỉ`, `đi đường nào`, `ADDRESS_FILLER_SUFFIXES`) và từ đồng nghĩa (`quán ăn đêm`, `ăn đêm`, `quán ăn sáng`, `cà phê sân vườn`, `nhà thuốc tây`).
- **Tương thích CI**: `schema.py`, `normalizer.py`, `wordpiece.py`, `postprocess.py`, `dataset_gen.py` chỉ dùng stdlib Python (không phụ thuộc `torch`/`transformers`/`onnx`).
- **Schema nhãn**: `intent` (4 lớp: `ADDRESS`, `POI`, `NEARBY_CATEGORY`, `HYBRID`), `category` (8 lớp: `none`, `food`, `coffee`, `gas`, `atm`, `hospital`, `hotel`, `other`), `near_me` (binary sigmoid), `slots` (13 nhãn BIO).

*(Artifacts trước được giữ nguyên: **v3.1** tại `data-pipeline/output/query_nlu/`, **v4.0** tại `data-pipeline/output/query_nlu_v4/`, **v4.1** tại `data-pipeline/output/query_nlu_v4_1/`.)*

## Lệnh tái lập (v4.0 → v4.1 trên CUDA)
```powershell
pip install -r data-pipeline/query_nlu/requirements.txt
# Cài PyTorch CUDA (ví dụ GTX 1660 SUPER / CUDA 12.6):
# python -m pip install --no-cache-dir torch==2.14.1+cu126 --index-url https://download.pytorch.org/whl/cu126 --extra-index-url https://pypi.org/simple

$env:PYTHONUTF8 = 1
$env:PYTHONPATH = "data-pipeline"

# --- Bước A: Huấn luyện v4.0 (Teacher ViSoBERT + Student KD Phase A & B) ---
python -u -m query_nlu.dataset_gen `
  --packs-dir "<path-to-province-packs-v1.1.0>" `
  --output-dir data-pipeline/output/query_nlu_v4 `
  --num-samples 350000 --seed 202515

python -u -m query_nlu.teacher_phobert `
  --data-dir data-pipeline/output/query_nlu_v4 `
  --model-name uitnlp/visobert `
  --epochs 1 --batch-size 96 --grad-accum 2 `
  --lr-backbone 2e-5 --lr-head 2e-4 `
  --export-logits --export-batch-size 256 --device cuda

python -u -m query_nlu.distill_v4 `
  --data-dir data-pipeline/output/query_nlu_v4 `
  --teacher-logits data-pipeline/output/query_nlu_v4/teacher_logits.pt `
  --init-crf-from data-pipeline/output/query_nlu_v4/teacher_best.pt `
  --epochs 14 --batch-size 512 --lr 2.5e-3 `
  --alpha 0.6 --temperature 2.0 --dropout 0.1 --ema-decay 0.999 `
  --device cuda --eval-test
# Backup Phase A: Copy best.pt -> best_phaseA.pt rồi chạy Phase B (4 ep low-LR)

python -u -m query_nlu.distill_v4 `
  --data-dir data-pipeline/output/query_nlu_v4 `
  --teacher-logits data-pipeline/output/query_nlu_v4/teacher_logits.pt `
  --resume-from data-pipeline/output/query_nlu_v4/best_phaseA.pt `
  --epochs 4 --batch-size 512 --lr 3e-4 `
  --alpha 0.35 --temperature 1.5 --dropout 0.05 --ema-decay 0.999 `
  --device cuda --eval-test

# --- Bước B: Vá v4.1 (Blind-Spot Dataset + 6 ep FT + 3 ep Replay KD Polish) ---
python -u -m query_nlu.dataset_gen `
  --packs-dir "<path-to-province-packs-v1.1.0>" `
  --output-dir data-pipeline/output/query_nlu_v4_1 `
  --num-samples 350000 --seed 202516
Copy-Item data-pipeline/output/query_nlu_v4/vocab_v4.txt data-pipeline/output/query_nlu_v4_1/vocab_v4.txt -Force

python -u -m query_nlu.distill_v4 `
  --data-dir data-pipeline/output/query_nlu_v4_1 `
  --resume-from data-pipeline/output/query_nlu_v4/best.pt `
  --epochs 6 --batch-size 512 --lr 5e-4 `
  --dropout 0.08 --ema-decay 0.999 `
  --slot-loss-weight 2.5 --label-smoothing 0.02 `
  --seed 202516 --device cuda --eval-test
Copy-Item data-pipeline/output/query_nlu_v4_1/best.pt data-pipeline/output/query_nlu_v4_1/best_sup6ep.pt -Force

# Ghép train_replay.jsonl = 120,000 dòng đầu v4/train.jsonl (khớp teacher_logits.pt) + 180,000 dòng v4_1/train.jsonl
python -u -m query_nlu.distill_v4 `
  --data-dir data-pipeline/output/query_nlu_v4_1 `
  --train-file train_replay.jsonl `
  --teacher-logits data-pipeline/output/query_nlu_v4/teacher_logits.pt `
  --kd-prefix-rows 120000 `
  --resume-from data-pipeline/output/query_nlu_v4_1/best_sup6ep.pt `
  --epochs 3 --batch-size 512 --lr 2.5e-4 `
  --alpha 0.6 --temperature 2.0 --dropout 0.06 --ema-decay 0.999 `
  --slot-loss-weight 2.5 --label-smoothing 0.02 `
  --seed 202517 --device cuda --eval-test

# Export ONNX FP32 + INT8 (dynamic QUInt8) & benchmark
python -u -m query_nlu.export_onnx `
  --model-dir data-pipeline/output/query_nlu_v4_1 `
  --quant-mode all
```

## Kết quả đo thực tế (v1 → v2 → v3.1 → Teacher ViSoBERT → v4.0 → v4.1)

### Dữ liệu & thời gian huấn luyện (`NVIDIA GeForce GTX 1660 SUPER 6 GB`)
- Nguồn: **34/34** gói tỉnh `v1.1.0` (`v4.1`: `pool_pois = 191,766`, `pool_addresses = 73,349`, `pool_admins = 11,257`; split `297,500 / 26,250 / 26,250`).
- Teacher `uitnlp/visobert`: 1 ep `4,416.4 s` (peak VRAM `3,594.3 MB`); export `teacher_logits.pt` (`255.85 MB`) `1,334.1 s`.
- Student v4.0: Phase A (14 ep KD) `2,185.6 s` + Phase B (4 ep polish) `617.9 s`.
- Student v4.1: Supervised FT (6 ep) `968.9 s` + Replay KD Polish (3 ep trên 300k: 120k KD + 180k v4.1) `496.9 s` (peak VRAM `1,309.3 MB`).

### Kích thước & độ trễ suy luận v4.1 (CPU, batch=1, 200 runs)
| Biến thể | Kích thước | Mean (ms) | P50 (ms) | P95 (ms) |
| --- | ---: | ---: | ---: | ---: |
| `query_nlu_fp32.onnx` (1 thread) | `19.134 MB` | `0.701` | `0.717` | `0.874` |
| **`query_nlu_int8.onnx` (`quant-mode=all`, 1 thread)** | **`4.960 MB`** | `0.567` | `0.564` | `0.711` |
| **`query_nlu_int8.onnx` (`quant-mode=all`, 2 threads)** | **`4.960 MB`** | **`0.544`** | **`0.534`** | **`0.642`** |
| `vocab_v4.txt` | `80.8 KB` | — | — | — |

*(Cùng dung lượng `4.960 MB` với v4.0 INT8 — giảm **~3.86×** so với FP32 `19.134 MB`. Thời gian End-to-End 2 threads gồm normalize + tokenize + ONNX INT8 + Viterbi trên 100 câu mới: mean `0.898 ms`, P50 `0.858 ms`, P95 `1.218 ms`.)*

### Bảng tiến hóa & đối chiếu công bằng (`v4.0 INT8` vs `v4.1 INT8`)
| Tập & mô hình | Intent Acc | Category Acc | Near-me F1 | Slot Token Acc | Slot Span F1 | Exact Frame Acc |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| v1 Test INT8 (7,500) | `97.71%` | `92.21%` | `99.96%` | `97.48%` | `93.43%` | `85.03%` |
| v2 Test INT8 (7,500) | `98.03%` | `93.52%` | `99.96%` | `97.70%` | `94.38%` | `87.04%` |
| v3.1 Test INT8 (26,250) | `98.21%` | `93.85%` | `99.97%` | `97.29%` | `93.88%` | `86.76%` |
| Teacher ViSoBERT Val (26,250) | `97.99%` | `93.60%` | `99.91%` | `96.71%` | `92.94%` | `84.96%` |
| v4.0 INT8 on v4.0 Test (26,250) | `98.62%` | `94.35%` | `99.96%` | `97.85%` | `95.70%` | `89.18%` |
| **v4.1 INT8 on v4.0 Test (26,250)** | `98.50%` | **`94.51%`** | `99.96%` | **`97.91%`** | **`95.85%`** | **`89.62%`** |
| v4.0 INT8 on v4.1 Test (26,250) | `84.06%` | `82.54%` | `97.80%` | `88.43%` | `83.56%` | `64.46%` |
| **v4.1 INT8 on v4.1 Test (26,250)** | **`98.64%`** | **`94.15%`** | **`99.96%`** | **`98.21%`** | **`96.44%`** | **`89.94%`** |
| v1 Gold INT8 (69) | `89.86%` | `88.41%` | `97.44%` | `84.69%` | `74.27%` | `56.52%` |
| v2 Gold INT8 (69) | `92.75%` | `95.65%` | `97.44%` | `87.41%` | `78.82%` | `63.77%` |
| v3.1 Gold INT8 (69) | `92.75%` | `98.55%` | `100.00%` | `92.10%` | `91.07%` | `86.96%` |
| Teacher ViSoBERT Gold (69) | `95.65%` | `97.10%` | `100.00%` | `93.58%` | `91.45%` | `84.06%` |
| v4.0 Gold INT8 (69) | `94.20%` | `97.10%` | `100.00%` | `94.32%` | `93.41%` | `88.41%` |
| **v4.1 Gold FP32 & INT8 (69)** | **`94.20%`** | **`98.55%`** | **`100.00%`** | `92.59%` | `91.29%` | `86.96%` |

*(0.00% tụt lượng tử hóa INT8 trên `gold_eval.json`; chênh đúng 1 câu ròng so với v4.0 — sửa `[68]` đúng `coffee` và `[59]` đúng `HYBRID`, đổi `[51]` Mường Thanh & `[55]` Vietcombank chi nhánh Tân Bình. Đổi lại **v4.1 thắng v4.0 ngay trên chính tập `v4.0 test` (`89.62%` vs `89.18%`)** và tăng **`+25.48%`** trên `v4.1 test`.)*

### Stress-test 200 câu ngẫu nhiên đa phong cách (16 tỉnh, unseen `test` bucket)
| Bộ kiểm tra | `v4.0 INT8` | **`v4.1 INT8`** | Thay đổi |
| --- | ---: | ---: | ---: |
| **100 câu cũ (`seed=20261224`, trùng train `2/100`)** | `71/100` | **`96/100`** | **`+25`** |
| **100 câu mới (`seed=20261225`, trùng train `3/100`)** | `65/100` *(đã hưởng normalizer v4.1)* | **`96/100`** | **`+31`** |

Chi tiết từng nhóm **v4.1 INT8** trên 100 câu cũ / 100 câu mới:
- **G1** Chuẩn có dấu, dấu phẩy: `10/10` / `10/10`
- **G2** Không dấu + viết tắt: `9/10` / `10/10`
- **G3** Trộn dấu + typo + dính `q`/`p`/`tp`: `10/10` / `10/10`
- **G4** Hẻm / xuyệt / sẹc / ngõ ngách / `số nhà` / 2 chữ cái: `10/10` / `10/10` *(cũ từ `2/10` → `10/10`)*
- **G5** Giọng nói / hội thoại dài: `9/10` / `10/10` *(cũ từ `5/10` → `9/10`)*
- **G6** Đảo trật tự (`Admin + Addr/POI`, `<Street> số <House>`): `9/10` / `9/10` *(cũ từ `4/10` → `9/10`)*
- **G7** HYBRID (POI + địa chỉ, có dấu phẩy / `số nhà`): `10/10` / `9/10` *(cũ từ `7/10` → `10/10`)*
- **G8** POI đa miền Bắc–Trung–Nam: `10/10` / `9/10` *(lỗi `080` do chữ Hán bị strip thành rỗng)*
- **G9** Slang / tìm danh mục (`quán ăn đêm`, `nhà thuốc tây`...): `10/10` / `10/10`
- **G10** Ca bẫy thực tế (ngày tháng, QL/TL, BV 175, `ngõ 6 ngách 12 hẻm 3`): `9/10` / `9/10`

### 15/15 đầu ra demo từ `query_nlu_int8.onnx` (v4.1) — **15/15 đúng**
| Input gốc | Intent / Cat / Near | Slots & `fts_keywords` | Conf |
| --- | --- | --- | ---: |
| `chỉ đường tới cây xăng gần đây` | `NEARBY_CATEGORY` / `gas` / `true` | `fts=""` | `0.9850` |
| `đổ xăng gần đây` | `NEARBY_CATEGORY` / `gas` / `true` | `fts=""` | `0.9853` |
| `tìm quán phở ngon quận 1` | `NEARBY_CATEGORY` / `food` / `false` | `admin="quan 1"` | `0.9620` |
| `rút tiền ở đâu gần nhất` | `NEARBY_CATEGORY` / `atm` / `true` | `fts=""` | `0.9859` |
| `bánh mì huỳnh hoa 26 lê thị riêng q1` | `HYBRID` / `food` / `false` | `poi="banh mi huynh hoa"`, `house="26"`, `street="le thi rieng"`, `admin="q1"` | `0.8945` |
| `185 xuyệt 12 ni sư huỳnh liên tân bình` | `ADDRESS` / `none` / `false` | `house="185/12"`, `street="ni su huynh lien"`, `admin="tan binh"` | `0.9794` |
| `Số 68 Đường số 10 Bình Tân` | `ADDRESS` / `none` / `false` | `house="68"`, `street="duong so 10"`, `admin="binh tan"` | `0.9844` |
| `142 nguyen suyy tan phu` *(typo)* | `ADDRESS` / `none` / `false` | `house="142"`, `street="nguyen suyy"`, `admin="tan phu"` | `0.9714` |
| `49 d9 phu lam` | `ADDRESS` / `none` / `false` | `house="49"`, `street="d9"`, `admin="phu lam"` | `0.9153` |
| `highlands coffee quan 3` | `POI` / `coffee` / `false` | `poi="highlands coffee"`, `admin="quan 3"` | `0.9755` |
| `quận 3 phở hòa pasteur` *(đảo thứ tự)* | `POI` / `food` / `false` | `poi="pho hoa pasteur"`, `admin="quan 3"` | `0.9802` |
| `nhà thuốc gần đây` | `NEARBY_CATEGORY` / `hospital` / `true` | `fts=""` | `0.9865` |
| `chỗ ngủ đà lạt` | `NEARBY_CATEGORY` / `hotel` / `false` | `admin="da lat"` | `0.9872` |
| `37 Bến Lội, Bình Trị Đông A, Quận Bình Tân` | `ADDRESS` / `none` / `false` | `house="37"`, `street="ben loi"`, `admin="binh tri dong a quan binh tan"` | `0.9641` |
| `55 Đường Thắng Nhì, Thắng Hải, Hàm Tân, Bình Thuận` | `ADDRESS` / `none` / `false` | `house="55"`, `street="duong thang nhi"`, `admin="thang hai ham tan binh thuan"` | `0.9822` |

## Contract tích hợp Phase 2 (Android)
Đóng gói 3 artifact trong `data-pipeline/output/query_nlu_v4_1/` (gitignored):
- `query_nlu_int8.onnx` (`4.960 MB`, 3 input tensors: `input_ids`, `attention_mask`, `feat_ids`)
- `vocab_v4.txt` (`80.8 KB`)
- `model_config.json` (`arch="v4"`, `input_mode="rich_accent_v4"`, `quant_mode="all"`, kèm tham số `crf` để giải mã Viterbi trên Kotlin)
