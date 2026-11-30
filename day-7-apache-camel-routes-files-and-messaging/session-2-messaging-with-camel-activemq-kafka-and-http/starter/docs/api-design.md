# API design: the product resource

Written in D2-S1 Lab 2, before the controller. `ProductResourceDesignTest` holds the API to it.

## Resources and URIs

| Resource | URI | Notes |
|---|---|---|
| The products | `/api/products` | A collection. Nouns, plural, no verbs: not `/api/getProducts`. |
| One product | `/api/products/{key}` | The key is chosen by the client (`cotton-kurta`), lower-case words joined by hyphens. |
| A supplier's feed | `/api/supplier-feeds/{supplier}` | A resource you can only POST to: it processes what it is sent. |

Filters, paging and sorting are query parameters of the collection (`?category=fashion&status=PUBLISHED&page=0&size=20`);
they select from the resource, they do not name another one.

## Methods

| Request | Does | Safe | Idempotent | Success | Other answers |
|---|---|---|---|---|---|
| `GET /api/products` | One page of products | yes | yes | `200` with `items`, `page`, `size`, `totalItems`, `totalPages` | `400` for `size=0` or an unknown `status` |
| `GET /api/products/{key}` | One product with its variants | yes | yes | `200` | `404` |
| `POST /api/products` | Creates a product | no | **no** | `201`, `Location: /api/products/{key}`, the product | `400` validation, `409` key taken |
| `PUT /api/products/{key}` | Replaces the product's details | no | yes | `200`, the product | `400`, `404` (PUT does not create) |
| `DELETE /api/products/{key}` | Removes the product | no | yes | `204`, no body | `404` |

- **Safe** means the request changes nothing; a client, a cache or a crawler may send it freely.
- **Idempotent** means sending it twice leaves the server in the same state as sending it once, so a client that
  got no answer may simply send it again. `PUT` and `DELETE` are; `POST` is not, and the second identical `POST`
  is refused with `409`.
- A second `DELETE` answers `404`: the state is the same as after the first, the status reports what this call
  found. Answering `204` again would also be defensible; we chose to tell the truth.
- `PUT` carries the whole product (without key and variants); a field left out is not "unchanged", it is invalid.
  There is no `PATCH` in this API.
- The collection is always a page, with a default `size` of 20 and a maximum of 100, so no request can ask for
  everything.

## Status codes in use

`200` read or replaced · `201` created · `204` done, nothing to say · `400` the request is wrong ·
`404` no such resource · `405` not this method · `406` cannot answer in that format · `409` conflicts with the
current state · `415` cannot read that format · `500` our fault.

## Errors

One contract for every error, `application/problem+json` (RFC 9457); see `ApiExceptionHandler`.

```json
{
  "type": "https://api.shopcentral.example/problems/validation",
  "title": "Validation failed",
  "status": 400,
  "detail": "2 fields are not valid",
  "instance": "/api/products",
  "requestId": "0b7f6d1e-6f0c-4f0e-9a43-5d6f3a1c2b7e",
  "errors": [
    {"field": "key", "message": "must be lower-case words joined by hyphens"},
    {"field": "name", "message": "must not be blank"}
  ]
}
```

`type` values: `validation`, `malformed-body`, `invalid-request`, `not-found`, `conflict`, `internal-error`, and
for Spring MVC's own errors the status in words (`method-not-allowed`, `unsupported-media-type`, `bad-request`, …).
