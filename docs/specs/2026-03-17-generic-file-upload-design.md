# Generic File Upload System

**Date:** 2026-03-17
**Status:** Approved

## Overview

Generic, reusable file upload system for the Star Proteção platform. A single backend endpoint handles all uploads (sinistro docs, tenant logos, etc.), and reusable frontend components provide drag-and-drop UI with progress tracking.

## Backend

### Endpoint

`POST /api/v1/tenants/{tenantId}/files`

- **Auth:** Any authenticated tenant user (`OWNER`, `ADMIN`, `MANAGER`, `SELLER`)
- **Content-Type:** `multipart/form-data`
- **Params:**
  - `file` (MultipartFile, required) — max 10MB
  - `folder` (String, optional) — subdirectory: "sinistros", "logos", "avatars", etc.
- **Validation:**
  - Allowed types: `image/jpeg`, `image/png`, `image/gif`, `image/webp`, `application/pdf`
  - Max size: 10MB
- **Storage path:** `{tenantId}/{folder}/{uuid}_{originalFilename}`
- **Response (201):**

```json
{
  "id": "uuid",
  "url": "https://bucket.s3.../tenantId/logos/uuid_logo.png",
  "filename": "logo.png",
  "contentType": "image/png",
  "size": 45320,
  "createdAt": "2026-03-17T..."
}
```

### Download

`GET /api/v1/tenants/{tenantId}/files/{fileId}` — streams the file from S3. For public images (logos), the S3 URL returned in the upload response can be used directly.

### Delete

`DELETE /api/v1/tenants/{tenantId}/files/{fileId}` — deletes from S3 and database. Auth: `OWNER`, `ADMIN`.

### Database

New table `file_resources`:

```sql
CREATE TABLE file_resources (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL REFERENCES tenants(id),
  stored_path VARCHAR(500) NOT NULL,
  original_filename VARCHAR(255) NOT NULL,
  content_type VARCHAR(100) NOT NULL,
  file_size BIGINT NOT NULL,
  folder VARCHAR(100),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
```

### Files to create/modify

**New files:**
- `FileResource` entity
- `FileResourceRepository`
- `FileResourceResponse` DTO
- `FileService`
- `FileController`
- `V31__create_file_resources_table.sql`

**Modified:**
- `StorageService` — add `getPublicUrl(key)` method

## Frontend

### apiFetch modification

Remove hardcoded `Content-Type: application/json` when body is `FormData`. The browser sets `multipart/form-data` with boundary automatically.

### API client

```typescript
// In api.ts
filesApi.upload(tenantId, file, folder?) → FileResource
filesApi.delete(tenantId, fileId) → void
```

### Hook: useUpload

Uses `XMLHttpRequest` for progress tracking (fetch doesn't support upload progress).

```typescript
const { upload, progress, isUploading, error } = useUpload({
  tenantId,
  folder: "logos",
  onComplete: (fileResource) => { /* use URL */ },
  onError: (error) => { /* handle */ },
});
```

### Components

**ImageUpload** — single image with preview:
```tsx
<ImageUpload
  tenantId={tenantId}
  folder="logos"
  initialUrl={tenant.logoUrl}
  onUploadComplete={(url) => updateTenant({ logoUrl: url })}
  onRemove={() => updateTenant({ logoUrl: null })}
/>
```

**FileUpload** — multi-file with progress list:
```tsx
<FileUpload
  tenantId={tenantId}
  folder="sinistros"
  accept="image/*,application/pdf"
  maxFiles={10}
  onUploadComplete={(files) => { /* associate with sinistro */ }}
/>
```

### File structure

```
src/
├── star_protecao/
│   ├── api.ts              # + filesApi
│   └── hooks/
│       └── use-upload.ts   # upload hook with progress
└── star_protecao_web/
    └── components/
        └── ui/
            ├── file-upload.tsx    # multi-file drag & drop
            └── image-upload.tsx   # single image with preview
```

## Integration points

1. **Sinistro documents** — `FileUpload` in sinistro detail page
2. **Tenant logo** — `ImageUpload` in tenant settings/admin
3. **Future** — any form needing files uses the same components
