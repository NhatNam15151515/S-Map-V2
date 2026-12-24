"""Tiny explicit Transformer encoder for Joint Intent + Category + Spatial + BIO Slot Tagging."""

import math

import torch
import torch.nn as nn
import torch.nn.functional as F


class MultiHeadSelfAttention(nn.Module):
    """Explicit MHA with simple matmul/softmax for clean ONNX opset 17 export & INT8 quantization."""

    def __init__(self, d_model: int, n_heads: int, dropout: float) -> None:
        super().__init__()
        if d_model % n_heads != 0:
            raise ValueError(f"d_model ({d_model}) must be divisible by n_heads ({n_heads})")
        self.n_heads = n_heads
        self.head_dim = d_model // n_heads
        self.scale = 1.0 / math.sqrt(self.head_dim)
        self.q_proj = nn.Linear(d_model, d_model)
        self.k_proj = nn.Linear(d_model, d_model)
        self.v_proj = nn.Linear(d_model, d_model)
        self.out_proj = nn.Linear(d_model, d_model)
        self.dropout = nn.Dropout(dropout)

    def forward(self, hidden: torch.Tensor, attention_mask: torch.Tensor) -> torch.Tensor:
        batch_size, seq_len, d_model = hidden.shape
        q = self.q_proj(hidden).view(batch_size, seq_len, self.n_heads, self.head_dim).transpose(1, 2)
        k = self.k_proj(hidden).view(batch_size, seq_len, self.n_heads, self.head_dim).transpose(1, 2)
        v = self.v_proj(hidden).view(batch_size, seq_len, self.n_heads, self.head_dim).transpose(1, 2)

        scores = torch.matmul(q, k.transpose(-2, -1)) * self.scale
        mask = attention_mask[:, None, None, :].to(scores.dtype)
        scores = scores + (1.0 - mask) * -10000.0
        probs = torch.softmax(scores, dim=-1)
        probs = self.dropout(probs)

        context = torch.matmul(probs, v).transpose(1, 2).contiguous().view(batch_size, seq_len, d_model)
        return self.out_proj(context)


class TinyTransformerBlock(nn.Module):
    def __init__(self, d_model: int, n_heads: int, d_ff: int, dropout: float) -> None:
        super().__init__()
        self.attn = MultiHeadSelfAttention(d_model, n_heads, dropout)
        self.norm1 = nn.LayerNorm(d_model)
        self.ff1 = nn.Linear(d_model, d_ff)
        self.ff2 = nn.Linear(d_ff, d_model)
        self.norm2 = nn.LayerNorm(d_model)
        self.dropout = nn.Dropout(dropout)

    def forward(self, x: torch.Tensor, attention_mask: torch.Tensor) -> torch.Tensor:
        x = self.norm1(x + self.dropout(self.attn(x, attention_mask)))
        ff_out = self.ff2(self.dropout(F.gelu(self.ff1(x))))
        return self.norm2(x + self.dropout(ff_out))


class TinyQueryNluModel(nn.Module):
    """~1.5M param encoder-only multi-task model designed for <5 ms CPU mobile inference."""

    def __init__(
        self,
        vocab_size: int = 8192,
        max_seq_len: int = 48,
        d_model: int = 128,
        n_heads: int = 4,
        n_layers: int = 3,
        d_ff: int = 384,
        num_intents: int = 4,
        num_categories: int = 8,
        num_slots: int = 13,
        dropout: float = 0.1,
    ) -> None:
        super().__init__()
        self.config = {
            "vocab_size": vocab_size,
            "max_seq_len": max_seq_len,
            "d_model": d_model,
            "n_heads": n_heads,
            "n_layers": n_layers,
            "d_ff": d_ff,
            "num_intents": num_intents,
            "num_categories": num_categories,
            "num_slots": num_slots,
            "dropout": dropout,
        }
        self.token_emb = nn.Embedding(vocab_size, d_model, padding_idx=0)
        self.pos_emb = nn.Embedding(max_seq_len, d_model)
        self.emb_norm = nn.LayerNorm(d_model)
        self.emb_dropout = nn.Dropout(dropout)
        self.layers = nn.ModuleList(
            [TinyTransformerBlock(d_model, n_heads, d_ff, dropout) for _ in range(n_layers)]
        )
        self.pool_proj = nn.Linear(d_model * 2, d_model)
        self.pool_norm = nn.LayerNorm(d_model)
        self.intent_head = nn.Linear(d_model, num_intents)
        self.category_head = nn.Linear(d_model, num_categories)
        self.near_me_head = nn.Linear(d_model, 1)
        self.slot_head = nn.Linear(d_model, num_slots)

    def forward(
        self,
        input_ids: torch.Tensor,
        attention_mask: torch.Tensor,
    ) -> tuple[torch.Tensor, torch.Tensor, torch.Tensor, torch.Tensor]:
        seq_len = input_ids.shape[1]
        positions = torch.arange(seq_len, device=input_ids.device, dtype=torch.long).unsqueeze(0)
        hidden = self.token_emb(input_ids) + self.pos_emb(positions)
        hidden = self.emb_dropout(self.emb_norm(hidden))

        for layer in self.layers:
            hidden = layer(hidden, attention_mask)

        cls_vec = hidden[:, 0, :]
        mask_f = attention_mask.unsqueeze(-1).to(hidden.dtype)
        mean_vec = (hidden * mask_f).sum(dim=1) / mask_f.sum(dim=1).clamp(min=1.0)
        pooled = self.pool_norm(F.gelu(self.pool_proj(torch.cat([cls_vec, mean_vec], dim=-1))))

        intent_logits = self.intent_head(pooled)
        category_logits = self.category_head(pooled)
        near_me_logit = self.near_me_head(pooled).squeeze(-1)
        slot_logits = self.slot_head(hidden)
        return intent_logits, category_logits, near_me_logit, slot_logits

    def count_parameters(self) -> int:
        return sum(p.numel() for p in self.parameters())


class LinearChainCRF(nn.Module):
    """Exact Linear-chain CRF for BIO sequence loss (FP32-safe under AMP)."""

    def __init__(self, num_tags: int) -> None:
        super().__init__()
        self.num_tags = num_tags
        self.transitions = nn.Parameter(torch.zeros(num_tags, num_tags))
        self.start_transitions = nn.Parameter(torch.zeros(num_tags))
        self.end_transitions = nn.Parameter(torch.zeros(num_tags))
        nn.init.uniform_(self.transitions, -0.1, 0.1)
        nn.init.uniform_(self.start_transitions, -0.1, 0.1)
        nn.init.uniform_(self.end_transitions, -0.1, 0.1)

    def _compute_log_partition(self, emissions: torch.Tensor, mask: torch.Tensor) -> torch.Tensor:
        # emissions: [B, W, C], mask: [B, W] bool
        seq_len = emissions.shape[1]
        alpha = self.start_transitions.unsqueeze(0) + emissions[:, 0, :]
        for step in range(1, seq_len):
            emit_score = emissions[:, step, :].unsqueeze(1)  # [B, 1, C]
            trans_score = self.transitions.unsqueeze(0)  # [1, C, C]
            next_score = alpha.unsqueeze(2) + trans_score + emit_score  # [B, C, C]
            next_alpha = torch.logsumexp(next_score, dim=1)  # [B, C]
            step_mask = mask[:, step].unsqueeze(1)
            alpha = torch.where(step_mask, next_alpha, alpha)
        alpha = alpha + self.end_transitions.unsqueeze(0)
        return torch.logsumexp(alpha, dim=1)

    def _compute_gold_score(
        self,
        emissions: torch.Tensor,
        tags: torch.Tensor,
        mask: torch.Tensor,
    ) -> torch.Tensor:
        batch_size, seq_len = tags.shape
        batch_idx = torch.arange(batch_size, device=tags.device)
        score = self.start_transitions[tags[:, 0]] + emissions[batch_idx, 0, tags[:, 0]]
        for step in range(1, seq_len):
            step_mask = mask[:, step]
            prev_t = tags[:, step - 1]
            curr_t = tags[:, step]
            step_score = self.transitions[prev_t, curr_t] + emissions[batch_idx, step, curr_t]
            score = score + torch.where(step_mask, step_score, torch.zeros_like(step_score))
        lengths = mask.long().sum(dim=1).clamp(min=1)
        last_tags = tags[batch_idx, lengths - 1]
        return score + self.end_transitions[last_tags]

    def neg_log_likelihood(
        self,
        emissions: torch.Tensor,
        tags: torch.Tensor,
        mask: torch.Tensor,
    ) -> torch.Tensor:
        em_f = emissions.float()
        mask_b = mask.bool()
        safe_tags = tags.clamp(min=0)
        log_z = self._compute_log_partition(em_f, mask_b)
        gold = self._compute_gold_score(em_f, safe_tags, mask_b)
        total_tokens = mask_b.float().sum().clamp(min=1.0)
        return (log_z - gold).sum() / total_tokens

    def export_params(self) -> dict:
        return {
            "transitions": self.transitions.detach().cpu().float().tolist(),
            "start_transitions": self.start_transitions.detach().cpu().float().tolist(),
            "end_transitions": self.end_transitions.detach().cpu().float().tolist(),
        }


class PreLnSwiGLUBlock(nn.Module):
    """Pre-LN Transformer block with SwiGLU FFN using standard ONNX opset-17 ops."""

    def __init__(self, d_model: int, n_heads: int, d_ff: int, dropout: float) -> None:
        super().__init__()
        self.norm1 = nn.LayerNorm(d_model)
        self.attn = MultiHeadSelfAttention(d_model, n_heads, dropout)
        self.norm2 = nn.LayerNorm(d_model)
        self.w_gate = nn.Linear(d_model, d_ff)
        self.w_up = nn.Linear(d_model, d_ff)
        self.w_down = nn.Linear(d_ff, d_model)
        self.dropout = nn.Dropout(dropout)

    def forward(self, x: torch.Tensor, attention_mask: torch.Tensor) -> torch.Tensor:
        x = x + self.dropout(self.attn(self.norm1(x), attention_mask))
        h = self.norm2(x)
        ff = self.w_down(self.dropout(F.silu(self.w_gate(h)) * self.w_up(h)))
        return x + self.dropout(ff)


class QueryNluV4Model(nn.Module):
    """6L x d192 Pre-LN SwiGLU student with morphology features, Intent<->Slot coupling & CRF."""

    def __init__(
        self,
        vocab_size: int = 12288,
        max_seq_len: int = 48,
        d_model: int = 192,
        n_heads: int = 6,
        n_layers: int = 6,
        d_ff: int = 384,
        num_feat_states: int = 256,
        num_intents: int = 4,
        num_categories: int = 8,
        num_slots: int = 13,
        dropout: float = 0.1,
    ) -> None:
        super().__init__()
        self.config = {
            "vocab_size": vocab_size,
            "max_seq_len": max_seq_len,
            "d_model": d_model,
            "n_heads": n_heads,
            "n_layers": n_layers,
            "d_ff": d_ff,
            "num_feat_states": num_feat_states,
            "num_intents": num_intents,
            "num_categories": num_categories,
            "num_slots": num_slots,
            "dropout": dropout,
        }
        self.token_emb = nn.Embedding(vocab_size, d_model, padding_idx=0)
        self.pos_emb = nn.Embedding(max_seq_len, d_model)
        self.feat_emb = nn.Embedding(num_feat_states, d_model, padding_idx=0)
        self.emb_norm = nn.LayerNorm(d_model)
        self.emb_dropout = nn.Dropout(dropout)
        self.layers = nn.ModuleList(
            [PreLnSwiGLUBlock(d_model, n_heads, d_ff, dropout) for _ in range(n_layers)]
        )
        self.final_norm = nn.LayerNorm(d_model)
        self.pool_proj = nn.Linear(d_model * 2, d_model)
        self.slot_cond_proj = nn.Linear(d_model, d_model)
        self.slot_head = nn.Linear(d_model, num_slots)
        self.slot_to_intent = nn.Linear(num_slots * 2, d_model)
        self.joint_norm = nn.LayerNorm(d_model)
        self.intent_head = nn.Linear(d_model, num_intents)
        self.category_head = nn.Linear(d_model, num_categories)
        self.near_me_head = nn.Linear(d_model, 1)
        # CRF lives outside ONNX forward graph; exported as tiny 13x13 JSON matrices.
        self.crf = LinearChainCRF(num_slots)

    def forward(
        self,
        input_ids: torch.Tensor,
        attention_mask: torch.Tensor,
        feat_ids: torch.Tensor,
    ) -> tuple[torch.Tensor, torch.Tensor, torch.Tensor, torch.Tensor]:
        seq_len = input_ids.shape[1]
        positions = torch.arange(seq_len, device=input_ids.device, dtype=torch.long).unsqueeze(0)
        hidden = self.token_emb(input_ids) + self.pos_emb(positions) + self.feat_emb(feat_ids)
        hidden = self.emb_dropout(self.emb_norm(hidden))

        for layer in self.layers:
            hidden = layer(hidden, attention_mask)
        hidden = self.final_norm(hidden)

        cls_vec = hidden[:, 0, :]
        mask_f = attention_mask.unsqueeze(-1).to(hidden.dtype)
        mean_vec = (hidden * mask_f).sum(dim=1) / mask_f.sum(dim=1).clamp(min=1.0)
        pooled_base = F.gelu(self.pool_proj(torch.cat([cls_vec, mean_vec], dim=-1)))

        # Bidirectional Intent <-> Slot coupling.
        slot_ctx = hidden + self.slot_cond_proj(pooled_base).unsqueeze(1)
        slot_logits = self.slot_head(slot_ctx)
        slot_probs = torch.softmax(slot_logits, dim=-1) * mask_f
        slot_mean = slot_probs.sum(dim=1) / mask_f.sum(dim=1).clamp(min=1.0)
        slot_max = (slot_probs + (1.0 - mask_f) * -1.0).amax(dim=1).clamp(min=0.0)
        joint_pooled = self.joint_norm(pooled_base + self.slot_to_intent(torch.cat([slot_mean, slot_max], dim=-1)))

        intent_logits = self.intent_head(joint_pooled)
        category_logits = self.category_head(joint_pooled)
        near_me_logit = self.near_me_head(joint_pooled).squeeze(-1)
        return intent_logits, category_logits, near_me_logit, slot_logits

    def count_parameters(self) -> int:
        return sum(p.numel() for p in self.parameters())
