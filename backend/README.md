# S-Map V2 — Go PostGIS Backend (`backend/`)

Dịch vụ Backend nghiệp vụ viết bằng **Go (`chi` + `pgx/v5` + `sqlc`) + PostgreSQL/PostGIS + Cloudflare R2**.

## Khởi chạy cục bộ (Local Dev)
```powershell
# 1. Khởi chạy PostgreSQL 16 + PostGIS 3.4
docker compose up -d

# 2. Chạy Goose migration
goose -dir sql/migrations postgres "postgres://smap:smap_dev_password@localhost:5432/smap?sslmode=disable" up

# 3. Copy biến môi trường mẫu và chạy server
Copy-Item .env.example .env
go run ./cmd/api
```

## Kiểm chứng chất lượng
```powershell
go vet ./...
go build ./...
go test -v ./...
```
