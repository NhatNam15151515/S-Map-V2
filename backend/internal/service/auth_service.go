package service

import (
	"context"
	"errors"
	"fmt"
	"strings"
	"time"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/repo"
	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgtype"
	"google.golang.org/api/idtoken"
)

type GoogleClaims struct {
	Subject     string
	Email       string
	DisplayName string
	AvatarURL   string
}

// GoogleTokenVerifier abstracts Google ID token validation for deterministic unit testing.
type GoogleTokenVerifier interface {
	Verify(ctx context.Context, rawIDToken string) (GoogleClaims, error)
}

type GoogleIDTokenVerifier struct {
	clientID string
}

func NewGoogleIDTokenVerifier(clientID string) *GoogleIDTokenVerifier {
	return &GoogleIDTokenVerifier{clientID: clientID}
}

func (v *GoogleIDTokenVerifier) Verify(ctx context.Context, rawIDToken string) (GoogleClaims, error) {
	if strings.TrimSpace(rawIDToken) == "" || strings.TrimSpace(v.clientID) == "" {
		return GoogleClaims{}, ErrUnauthorized
	}
	payload, err := idtoken.Validate(ctx, rawIDToken, v.clientID)
	if err != nil {
		return GoogleClaims{}, ErrUnauthorized
	}
	sub, _ := payload.Claims["sub"].(string)
	if strings.TrimSpace(sub) == "" {
		return GoogleClaims{}, ErrUnauthorized
	}
	email, _ := payload.Claims["email"].(string)
	name, _ := payload.Claims["name"].(string)
	picture, _ := payload.Claims["picture"].(string)

	return GoogleClaims{
		Subject:     sub,
		Email:       email,
		DisplayName: name,
		AvatarURL:   picture,
	}, nil
}

type AuthUser struct {
	ID          uuid.UUID `json:"id"`
	Email       string    `json:"email,omitempty"`
	DisplayName string    `json:"display_name"`
	AvatarURL   string    `json:"avatar_url,omitempty"`
}

type AuthSession struct {
	User         AuthUser  `json:"user"`
	AccessToken  string    `json:"access_token"`
	ExpiresAt    time.Time `json:"expires_at"`
	RefreshToken string    `json:"refresh_token"`
}

type AuthService struct {
	store    repo.Store
	tokens   *TokenManager
	verifier GoogleTokenVerifier
}

func NewAuthService(store repo.Store, tokens *TokenManager, verifier GoogleTokenVerifier) *AuthService {
	return &AuthService{
		store:    store,
		tokens:   tokens,
		verifier: verifier,
	}
}

func (s *AuthService) SignInWithGoogle(ctx context.Context, idToken string) (AuthSession, error) {
	claims, err := s.verifier.Verify(ctx, idToken)
	if err != nil {
		return AuthSession{}, ErrUnauthorized
	}

	user, err := s.store.UpsertUserByGoogleSub(ctx, repo.UpsertUserByGoogleSubParams{
		GoogleSub:   claims.Subject,
		Email:       pgtype.Text{String: claims.Email, Valid: claims.Email != ""},
		DisplayName: claims.DisplayName,
		AvatarUrl:   pgtype.Text{String: claims.AvatarURL, Valid: claims.AvatarURL != ""},
	})
	if err != nil {
		return AuthSession{}, fmt.Errorf("upsert google user: %w", err)
	}

	return s.issueSession(ctx, user)
}

func (s *AuthService) RefreshSession(ctx context.Context, rawRefreshToken string) (AuthSession, error) {
	trimmed := strings.TrimSpace(rawRefreshToken)
	if trimmed == "" {
		return AuthSession{}, ErrUnauthorized
	}
	tokenHash := HashToken(trimmed)

	activeToken, err := s.store.GetActiveRefreshTokenByHash(ctx, tokenHash)
	if err != nil {
		if errors.Is(err, pgx.ErrNoRows) {
			return AuthSession{}, ErrUnauthorized
		}
		return AuthSession{}, fmt.Errorf("lookup refresh token: %w", err)
	}

	var rotated AuthSession
	err = s.store.ExecTx(ctx, func(q repo.Querier) error {
		if revokeErr := q.RevokeRefreshToken(ctx, tokenHash); revokeErr != nil {
			return fmt.Errorf("revoke previous refresh token: %w", revokeErr)
		}
		user, userErr := q.GetUserByID(ctx, activeToken.UserID)
		if userErr != nil {
			return fmt.Errorf("load user for refresh: %w", userErr)
		}
		session, issueErr := s.issueSessionWithQuerier(ctx, q, user)
		if issueErr != nil {
			return issueErr
		}
		rotated = session
		return nil
	})
	if err != nil {
		return AuthSession{}, err
	}
	return rotated, nil
}

func (s *AuthService) Logout(ctx context.Context, rawRefreshToken string) error {
	trimmed := strings.TrimSpace(rawRefreshToken)
	if trimmed == "" {
		return nil
	}
	return s.store.RevokeRefreshToken(ctx, HashToken(trimmed))
}

func (s *AuthService) issueSession(ctx context.Context, user repo.User) (AuthSession, error) {
	return s.issueSessionWithQuerier(ctx, s.store, user)
}

func (s *AuthService) issueSessionWithQuerier(ctx context.Context, q repo.Querier, user repo.User) (AuthSession, error) {
	accessToken, expiresAt, err := s.tokens.GenerateAccessToken(user.ID)
	if err != nil {
		return AuthSession{}, err
	}
	rawRefresh, refreshHash, refreshExpiresAt, err := s.tokens.GenerateRefreshToken()
	if err != nil {
		return AuthSession{}, err
	}
	if _, err := q.CreateRefreshToken(ctx, repo.CreateRefreshTokenParams{
		UserID:    user.ID,
		TokenHash: refreshHash,
		ExpiresAt: pgtype.Timestamptz{Time: refreshExpiresAt, Valid: true},
	}); err != nil {
		return AuthSession{}, fmt.Errorf("persist refresh token: %w", err)
	}

	return AuthSession{
		User: AuthUser{
			ID:          user.ID,
			Email:       user.Email.String,
			DisplayName: user.DisplayName,
			AvatarURL:   user.AvatarUrl.String,
		},
		AccessToken:  accessToken,
		ExpiresAt:    expiresAt,
		RefreshToken: rawRefresh,
	}, nil
}
