# Supplier feeds

Sample files for the supplier-feed routes of catalog-service. `feeds/inbox/` is the folder the routes watch:
copy a file into it and it is imported within a second or two.

| File | What it is | What happens when it is dropped into `inbox/` |
|---|---|---|
| `northfield.json` | The first supplier's feed, JSON: `{"supplier": …, "items": […]}` | Split into five items: four accepted and imported, the fifth rejected (northfield has no agreement for `garden`); the file moves to `done/` |
| `harbourline.xml` | The second supplier's feed, XML, products with variants inside | Unmarshalled, translated to the same model, split: four accepted, the heater rejected (`garden`); `done/` |
| `harbourline-autumn.xml` | A feed whose items take three ways | Two kettles and a book accepted; the radio (`audio`, a reviewed category) put into `review/` as a JSON file and not imported; the parasol rejected; `done/` |
| `empty.json` | A feed without items | A warning, nothing routed; `done/` |
| `broken.json` | A file that was cut off while it was written | Cannot be unmarshalled; the file moves to `error/` and the log has the reason |
| `unsupported.csv` | A format no branch of the route knows | The `otherwise` of the choice throws; `error/` |
| `too-long-sku.json` | Three items of one product; the second has a SKU that does not fit into its column | The first and third are imported; the second fails in the importer, its audit line still says `ACCEPTED`, and the file moves to `error/` although two of its items are in the catalogue |

From D8-S1 a feed is split and every item is routed by its content; the rules are in
`config-repo/catalog-service.yml` (`shopcentral.feed.agreements`, `review-categories`). The log `feed-audit`
has one line per item: `ACCEPTED`, `REVIEW` or `REJECTED`.

```
cp feeds/northfield.json feeds/inbox/          # Windows: copy feeds\northfield.json feeds\inbox\
cp feeds/harbourline.xml feeds/inbox/
cp feeds/broken.json feeds/inbox/
```

Then look at `logs/catalog-service.log` (search for `feed-`), at `feeds/done/`, `feeds/error/` and
`feeds/review/`, and at
`GET http://localhost:8081/api/products/wool-jumper` and `/api/products/cast-iron-pan`.

A file is taken once and moved away. To import it again, copy it again: the importer changes nothing the
second time and reports every item as `unchanged`.

Not everything in these files is new to the catalogue: `cast-iron-pan` and `linen-shirt` are in the seed, and
the feeds add variants to them.
