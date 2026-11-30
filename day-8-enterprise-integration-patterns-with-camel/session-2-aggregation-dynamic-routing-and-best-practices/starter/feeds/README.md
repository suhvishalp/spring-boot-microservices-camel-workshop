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
| `too-long-sku.json` | Three items; the second has a SKU that does not fit into its column (D8-S2) | The import of that item fails, is tried twice more, and the item ends as a file in `dead-letter/`; the other two are imported; `done/`; the feed's summary is closed by its timeout, one item short |
| `unsupported.csv` | A format no branch of the route knows | The `otherwise` of the choice throws; `error/` |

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

From D8-S2 every feed ends in a summary: one log line (`Feed feed-… of harbourline is complete (by size): …`)
and an entry in `GET http://localhost:8081/api/supplier-feeds/summaries`.

`feeds/agent/outbox/` belongs to the stand-alone agent (`./feed-agent.sh`, D8-S2): a JSON feed copied there is
posted to the catalogue's HTTP API and moved to `feeds/agent/sent/`.
