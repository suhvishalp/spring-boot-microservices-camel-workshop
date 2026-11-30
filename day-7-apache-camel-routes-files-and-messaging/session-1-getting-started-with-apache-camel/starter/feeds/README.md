# Supplier feeds

Sample files for the supplier-feed routes of catalog-service. `feeds/inbox/` is the folder the routes watch:
copy a file into it and it is imported within a second or two.

| File | What it is | What happens when it is dropped into `inbox/` |
|---|---|---|
| `northfield.json` | The first supplier's feed, JSON: `{"supplier": …, "items": […]}` | Imported; the fifth item is rejected in the report (category `garden` does not exist); the file moves to `done/` |
| `harbourline.xml` | The second supplier's feed, XML, products with variants inside | Unmarshalled, translated to the same model, imported; the last product is rejected; the file moves to `done/` |
| `broken.json` | A file that was cut off while it was written | Cannot be unmarshalled; the file moves to `error/` and the log has the reason |

```
cp feeds/northfield.json feeds/inbox/          # Windows: copy feeds\northfield.json feeds\inbox\
cp feeds/harbourline.xml feeds/inbox/
cp feeds/broken.json feeds/inbox/
```

Then look at `logs/catalog-service.log` (search for `feed-`), at `feeds/done/` and `feeds/error/`, and at
`GET http://localhost:8081/api/products/wool-jumper` and `/api/products/cast-iron-pan`.

A file is taken once and moved away. To import it again, copy it again: the importer changes nothing the
second time and reports every item as `unchanged`.
