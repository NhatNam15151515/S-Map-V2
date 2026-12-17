package storage

import (
	"bytes"
	"context"
	"errors"
	"fmt"
	"io"
	"os"
	"path/filepath"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/config"
	"github.com/aws/aws-sdk-go-v2/aws"
	"github.com/aws/aws-sdk-go-v2/credentials"
	"github.com/aws/aws-sdk-go-v2/service/s3"
	"github.com/aws/aws-sdk-go-v2/service/s3/types"
	"github.com/aws/smithy-go"
)

const (
	r2DefaultRegion = "auto"
	errCodeNoSuchKey = "NoSuchKey"
	errCodeNotFound  = "NotFound"
)

var (
	// ErrNotConfigured is returned when Cloudflare R2 credentials are missing.
	ErrNotConfigured = errors.New("cloudflare r2 storage is not configured")
	// ErrObjectNotFound is returned when the requested object key does not exist in R2.
	ErrObjectNotFound = errors.New("storage object not found")
)

// ObjectStore abstracts S3-compatible object storage (Cloudflare R2) for clean dependency injection and testing.
type ObjectStore interface {
	PutBytes(ctx context.Context, key string, contentType string, data []byte) error
	PutFile(ctx context.Context, key string, contentType string, localPath string) error
	GetBytes(ctx context.Context, key string) ([]byte, error)
	PublicURL(key string) string
}

// R2Client implements ObjectStore against Cloudflare R2 using AWS SDK v2 S3 API.
type R2Client struct {
	client *s3.Client
	cfg    config.R2Config
}

// NewR2Client constructs a Cloudflare R2 S3-compatible client purely from environment config.
func NewR2Client(cfg config.R2Config) (*R2Client, error) {
	if !cfg.IsConfigured() {
		return nil, ErrNotConfigured
	}

	awsCfg := aws.Config{
		Region: r2DefaultRegion,
		Credentials: credentials.NewStaticCredentialsProvider(
			cfg.AccessKeyID,
			cfg.SecretAccessKey,
			"",
		),
	}

	s3Client := s3.NewFromConfig(awsCfg, func(o *s3.Options) {
		o.BaseEndpoint = aws.String(cfg.EndpointURL())
		o.UsePathStyle = true
	})

	return &R2Client{
		client: s3Client,
		cfg:    cfg,
	}, nil
}

func (r *R2Client) PutBytes(ctx context.Context, key string, contentType string, data []byte) error {
	_, err := r.client.PutObject(ctx, &s3.PutObjectInput{
		Bucket:      aws.String(r.cfg.Bucket),
		Key:         aws.String(key),
		Body:        bytes.NewReader(data),
		ContentType: aws.String(contentType),
	})
	if err != nil {
		return fmt.Errorf("r2 put bytes %q: %w", key, err)
	}
	return nil
}

func (r *R2Client) PutFile(ctx context.Context, key string, contentType string, localPath string) error {
	f, err := os.Open(filepath.Clean(localPath)) //nolint:gosec // localPath is an internal artifact path
	if err != nil {
		return fmt.Errorf("open local file %q: %w", localPath, err)
	}
	defer func() { _ = f.Close() }()

	_, err = r.client.PutObject(ctx, &s3.PutObjectInput{
		Bucket:      aws.String(r.cfg.Bucket),
		Key:         aws.String(key),
		Body:        f,
		ContentType: aws.String(contentType),
	})
	if err != nil {
		return fmt.Errorf("r2 put file %q: %w", key, err)
	}
	return nil
}

func (r *R2Client) GetBytes(ctx context.Context, key string) ([]byte, error) {
	out, err := r.client.GetObject(ctx, &s3.GetObjectInput{
		Bucket: aws.String(r.cfg.Bucket),
		Key:    aws.String(key),
	})
	if err != nil {
		if isNotFoundError(err) {
			return nil, ErrObjectNotFound
		}
		return nil, fmt.Errorf("r2 get object %q: %w", key, err)
	}
	defer func() { _ = out.Body.Close() }()

	data, err := io.ReadAll(out.Body)
	if err != nil {
		return nil, fmt.Errorf("r2 read object %q: %w", key, err)
	}
	return data, nil
}

func (r *R2Client) PublicURL(key string) string {
	return r.cfg.PublicURL(key)
}

func isNotFoundError(err error) bool {
	var noSuchKey *types.NoSuchKey
	if errors.As(err, &noSuchKey) {
		return true
	}
	var apiErr smithy.APIError
	if errors.As(err, &apiErr) {
		code := apiErr.ErrorCode()
		return code == errCodeNoSuchKey || code == errCodeNotFound
	}
	return false
}
