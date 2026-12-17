package service_test

import (
	"context"
	"errors"
	"testing"
	"time"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/repo"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/service"
	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgtype"
)

type fakeGoogleVerifier struct {
	claims service.GoogleClaims
	err    error
}

func (f fakeGoogleVerifier) Verify(_ context.Context, _ string) (service.GoogleClaims, error) {
	return f.claims, f.err
}

type inMemoryAuthStore struct {
	repo.Querier
	usersByID  map[uuid.UUID]repo.User
	usersBySub map[string]repo.User
	tokens     map[string]repo.RefreshToken
}

func newInMemoryAuthStore() *inMemoryAuthStore {
	return &inMemoryAuthStore{
		usersByID:  make(map[uuid.UUID]repo.User),
		usersBySub: make(map[string]repo.User),
		tokens:     make(map[string]repo.RefreshToken),
	}
}

func (s *inMemoryAuthStore) ExecTx(_ context.Context, fn func(q repo.Querier) error) error {
	return fn(s)
}

func (s *inMemoryAuthStore) UpsertUserByGoogleSub(_ context.Context, arg repo.UpsertUserByGoogleSubParams) (repo.User, error) {
	if existing, ok := s.usersBySub[arg.GoogleSub]; ok {
		existing.DisplayName = arg.DisplayName
		s.usersBySub[arg.GoogleSub] = existing
		s.usersByID[existing.ID] = existing
		return existing, nil
	}
	u := repo.User{
		ID:          uuid.New(),
		GoogleSub:   arg.GoogleSub,
		Email:       arg.Email,
		DisplayName: arg.DisplayName,
		AvatarUrl:   arg.AvatarUrl,
	}
	s.usersBySub[arg.GoogleSub] = u
	s.usersByID[u.ID] = u
	return u, nil
}

func (s *inMemoryAuthStore) GetUserByID(_ context.Context, id uuid.UUID) (repo.User, error) {
	u, ok := s.usersByID[id]
	if !ok {
		return repo.User{}, pgx.ErrNoRows
	}
	return u, nil
}

func (s *inMemoryAuthStore) CreateRefreshToken(_ context.Context, arg repo.CreateRefreshTokenParams) (repo.RefreshToken, error) {
	rt := repo.RefreshToken{
		ID:        uuid.New(),
		UserID:    arg.UserID,
		TokenHash: arg.TokenHash,
		ExpiresAt: arg.ExpiresAt,
	}
	s.tokens[arg.TokenHash] = rt
	return rt, nil
}

func (s *inMemoryAuthStore) GetActiveRefreshTokenByHash(_ context.Context, tokenHash string) (repo.RefreshToken, error) {
	rt, ok := s.tokens[tokenHash]
	if !ok || rt.RevokedAt.Valid || time.Now().After(rt.ExpiresAt.Time) {
		return repo.RefreshToken{}, pgx.ErrNoRows
	}
	return rt, nil
}

func (s *inMemoryAuthStore) RevokeRefreshToken(_ context.Context, tokenHash string) error {
	if rt, ok := s.tokens[tokenHash]; ok {
		rt.RevokedAt = pgtype.Timestamptz{Time: time.Now().UTC(), Valid: true}
		s.tokens[tokenHash] = rt
	}
	return nil
}

func TestTokenManager_ValidAndExpired(t *testing.T) {
	mgr := service.NewTokenManager("12345678901234567890123456789012", "smap-api", time.Minute, time.Hour)
	uid := uuid.New()

	token, _, err := mgr.GenerateAccessToken(uid)
	if err != nil {
		t.Fatalf("generate token: %v", err)
	}
	parsed, err := mgr.ParseAccessToken(token)
	if err != nil || parsed != uid {
		t.Fatalf("expected %s, got %s (err=%v)", uid, parsed, err)
	}

	expiredMgr := service.NewTokenManager("12345678901234567890123456789012", "smap-api", -time.Minute, time.Hour)
	expiredToken, _, _ := expiredMgr.GenerateAccessToken(uid)
	_, err = mgr.ParseAccessToken(expiredToken)
	if !errors.Is(err, service.ErrTokenExpired) {
		t.Fatalf("expected ErrTokenExpired, got %v", err)
	}
}

func TestAuthService_GoogleSignInRefreshRotationAndLogout(t *testing.T) {
	store := newInMemoryAuthStore()
	tokens := service.NewTokenManager("12345678901234567890123456789012", "smap-api", 15*time.Minute, 24*time.Hour)
	verifier := fakeGoogleVerifier{
		claims: service.GoogleClaims{
			Subject:     "google-sub-123",
			Email:       "nam@smap.vn",
			DisplayName: "Nam",
		},
	}
	svc := service.NewAuthService(store, tokens, verifier)

	ctx := context.Background()
	session1, err := svc.SignInWithGoogle(ctx, "valid-google-id-token")
	if err != nil {
		t.Fatalf("sign in failed: %v", err)
	}
	if session1.AccessToken == "" || session1.RefreshToken == "" || session1.User.DisplayName != "Nam" {
		t.Fatalf("unexpected session: %+v", session1)
	}

	// Rotate refresh token
	session2, err := svc.RefreshSession(ctx, session1.RefreshToken)
	if err != nil {
		t.Fatalf("refresh failed: %v", err)
	}
	if session2.RefreshToken == session1.RefreshToken {
		t.Fatal("expected rotated refresh token to differ from previous token")
	}

	// Replay old refresh token must fail
	if _, err := svc.RefreshSession(ctx, session1.RefreshToken); !errors.Is(err, service.ErrUnauthorized) {
		t.Fatalf("expected ErrUnauthorized on replayed refresh token, got %v", err)
	}

	// Logout revokes current refresh token
	if err := svc.Logout(ctx, session2.RefreshToken); err != nil {
		t.Fatalf("logout failed: %v", err)
	}
	if _, err := svc.RefreshSession(ctx, session2.RefreshToken); !errors.Is(err, service.ErrUnauthorized) {
		t.Fatalf("expected ErrUnauthorized after logout, got %v", err)
	}
}
