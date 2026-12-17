# db8

webOS's database service: `palm://com.palm.db`, and `palm://com.palm.tempdb`, the same API
kept in memory. Lunacy's is `AndroidLuna/src/main/java/org/webosarchive/lunacy/card/Db8.kt`,
on SQLite. Everything below was measured on the reference TouchPad (webOS CE 3.1.0) with
`Workbench/probe/db8probe.sh` and `db8watch.sh`, run there as the probe app. The same calls run
in Lunacy with `Workbench/probe/db8-lunacy.js`, and all 41 of them answer as the TouchPad did,
apart from ids, revisions and page tokens.

## Kinds

- `putKind` takes `{id, owner, indexes, extends, …}` and replies `{"returnValue":true}`.
  Registering a kind again replaces it.
- Only the owner may put or delete a kind: `-3963 "db: permission denied"`.
- An unknown kind: `-3970 "kind not registered: '<id>'"` (from `delKind`, `put`, `find` and
  the rest).
- **Packages register kinds at install.** An app or service folder's
  `configuration/db/kinds/<file>` holds `putKind` parameters, and
  `configuration/db/permissions/<file>` holds a `putPermissions` array, whose callers may end
  in `*` ("com.palm.service.calendar.*") and whose operations are `create`, `read`, `update`,
  `delete` (and `extend`). Lunacy's `Configurator` registers them at startup and after each
  install, as webOS's configurator did. `configuration/tempdb/` does the same for tempdb.
- Who may use a kind's objects: its owner, callers it grants, and (Lunacy's rule, not
  measured) callers named as the owner's package, such as an app and its service
  (`com.foo.app` and `com.foo.app.service`).

## Objects

- Ids are `"++"` and 14 characters from `+0-9A-Z_a-z`, e.g. `++OQr0ZzLoW+aYAl`, and sort in
  creation order. `_rev` comes from one counter for the whole database.
- `put {objects}` replies `{"returnValue":true,"results":[{"id","rev"}, …]}`.
  - No `_kind`: `-3969 "db: kind not specified"`.
  - An existing `_id` without `_rev`: `-3960 "db: _rev must be specified for existing objects"`.
  - A stale `_rev`: `-3961 "db: revision mismatch - expected <n>, got <m>"`.
  - With the current `_rev`, the object is replaced.
- `get {ids}` returns the objects, `_id`, `_kind` and `_rev` included; missing ids are left
  out, and deleted objects come back with `"_del": true`.
- `merge {objects}` merges props by `_id` and returns `{id, rev}` results. An `_id` that
  doesn't exist yet, given with a `_kind`, is created, as `put` would (palmprofile keeps its
  token object that way). `merge {query, props}` returns `{"count": n}`.
- `del {ids}` marks objects `_del` and returns `{id, rev}`; with `"purge": true` they're
  removed and only `{id}` returns. `del {query}` returns `{"count": n}`.
- `reserveIds {count}` returns `{"ids": [...]}`, as the TouchPad does (measured 2026-10-10): `count` 0 gives `[]`, a negative one error 22 ("value out of range"), more than 1000 error -3967 ("cannot reserve more than 1000 ids"). mojomail-eas keeps a pool of reserved ids and asked for 0 and then -1; Lunacy had answered at least one id, which threw its count off. `batch {operations: [{method, params}]}`
  returns `{"responses": [...]}`.

## Queries

- `find {query: {from, where, orderBy, desc, limit, page, select, incDel}}` returns
  `{"results": [...]}`. The default order is by `_id`.
- **An index must serve the query**, or it fails with `-3965 "db: no index for query"`. The
  props compared with `=` come first in the index, in any order; then at most one prop with
  another operator; `orderBy` is that prop, or the next prop of the index.
- Operators: `=` (a list value means any of them), `!=`, `<`, `<=`, `>`, `>=`, `%`
  (prefix) and, in `search`, `?` (word prefix). An array prop matches if any element does.
- `limit` defaults to 500, the maximum. When the results fill the limit, `next` holds a page
  token for `page`, even when nothing is left.
- `select` returns only the named props (not even `_id`); `"count": true` adds the total.
- `filter` isn't allowed in `find` (`-3978 "db: filter not allowed in find"`); `search`
  allows it, and always adds `count`.
- `incDel` with an `orderBy` fails: `-3978 "db: query order not compatible with where clause"`.
- A query with no `from`: code 22, `invalid parameters: caller='<app>' error='required property
  not found - 'from' for property 'query''`.

## Watches

- `find` with `"watch": true` returns its results, then `{"returnValue":true,"fired":true}`
  when anything the query could return changes, and ends. Enyo's `DbService` sends `watch`
  alone, without `subscribe`.
- The `watch {query}` method replies `{"returnValue":true}`, then fires the same way.
- Watches are one-shot: apps query again after `fired`.
- A watch on a kind hears the kinds that extend it, those registered after the watch began
  too (db8 indexes an object in each kind its kind extends). Lunacy matches a change against
  the kinds as they are at the change, not as they were at the watch (2026-12-17: a Calendar
  open while WebCal was installed never saw its events).

## What the mail services needed (2026-10-07)

From Open webOS's db8 source (LG's release of HP's), and measured where marked:

- **A put or merge that changes nothing is no update** (`MojDb::putObj`: "if nothing changed,
  don't do the update"): the object keeps its revision, nothing is written, and no watch fires;
  the reply carries the unchanged revision, and a query merge still counts it. Equality is
  db8's (`MojObject` ==): a null is not a missing key, so the first merge of `"error": null`
  into an object without `error` is a change (db8 keeps the null; `mergeInto` deletes nothing)
  and the next one isn't. Lunacy took a revision for every put and merge until 2026-11-09, and
  Palm's mail services clear an account's `error` or `retry` each time Email opens, so Email's
  account watch fired once per account and rebuilt its whole account list each time: a flash
  per account on the Fold3. Measured on the reference TouchPad (2026-11-09, as the probe app):
  merging `a: 1` into `a: 1` kept the revision; merging `b: null` into an object without `b`
  took one and stored the null; a query merge of `error: null` into an object whose `error`
  was already null answered `count: 1` and kept the revision.

- **Every kind has db8's own `_id` index** (`MojDbKind::IdIndexJson`, `incDel`), so a query on
  `_id` is always served.
- **`incDel` indexes** lead with `_del`, and a query that doesn't name `_del` is served by
  them as `_del = false`. A query that names `_del` (the mail services watch `_del` in
  `[false, true]`) gets deleted objects too; a live object counts as `_del: false`.
- **Revision sets** (`revSets`, `MojDbRevisionSet`): for the kind and the kinds it extends, a
  new object, or one where any prop of a set changed, gets the set's prop set to its new
  `_rev`; otherwise the prop keeps what the object carries. `ImapConfigRev`, `UpsyncRev`,
  `_revSmtp` and `EmailProcessorRev` are how the mail services and Email hear of changes.
- **Objects inside arrays get an `_id`** (`MojDb::assignIds`): the next number of the revision
  counter, in hex. Measured: an account's capability provider is `{"_id": "44e", ...}` beside
  the account's `_rev` 1101. Records stored before Lunacy did this (2026-10-07) are given
  theirs once, when db8 starts (`nestedIds` in its meta table): Calendar reads a capability
  provider without one as disabled.
- **A prop under an array of objects** is every element's value
  (`capabilityProviders.capability`).
- **An index prop's `default`** stands for a missing prop: Email finds its messages by
  `flags.visible = true`, which is the default and never set.
- **Permissions inherit:** a kind with no entry for the caller (exact, then the longest matching
  wildcard: db8 keeps callers longest first, `LengthComp`, so `com.palm.*` wins over `*`) takes
  its first super kind's answer (`MojDbKind::objectPermission`).
- **merge creates** an object it doesn't find, with or without an `_id`, when it names a
  `_kind` (`MojDb::putImpl` with the merge flag).
- **search sorts what it finds** itself, so its `orderBy` needn't follow the index serving its
  `where`, as `find`'s must.

## Deleted objects and the purge

A deleted object is kept whole, marked `_del` with a new `_rev`, so watches and syncs see the
deletion (`MojDb::delObj` keeps the object and adds the flag). db8 removes deleted objects for
good once they have been deleted longer than its purge window. Built 2026-10-08 from Open
webOS's `MojDb::purge`/`purgeImpl` and measured on the reference TouchPad:

- **The window** is 7 days on the device (`/etc/palm/mojodb.conf` `"purgeWindow": 7`; the
  source's default is 14).
- **How it counts.** Each purge notes the revision the database is at, with the time (a
  RevTimestamp record), takes the newest note at least a window old, permanently removes every
  deleted object at or below that revision, remembers that revision, and drops the older
  notes. So nothing goes until purges have run for a window, and an object goes a window after
  the purge that followed its deletion.
- **When.** The `mojodbpurge` activity, the device's own file
  (`/etc/palm/activities/com.palm.db/com.palm.db.purge.json`: every 24 h, background,
  persistent, power), calls `com.palm.db/internal/scheduledPurge`; db8 answers at once,
  adopts the activity, purges, and completes it with `restart`. The device lists it with
  interval `1d`, local time. Its 5-minute space check is not built (no quotas), and tempdb has
  no scheduled purge on the device either.
- **`purgeStatus {}`**, open to anyone: `{"returnValue":true,"rev":-1}` until a purge has
  removed something, then the last purged revision. Sync engines compare it with their own
  last-synced revision to learn they missed deletions.
- **`purge {window}`** is for db8's admin callers only (the configurator, backup, migration
  and spacecadet services in `mojodb.conf`); anyone else gets
  `-3963 "db: permission denied"`, as `luna-send` from the device's root shell does. A window
  that isn't an integer: `22 "invalid parameters: caller='…' error='invalid type for property
  'window''"`. It answers `{"returnValue":true,"count":n}`. A debuggable Lunacy also lets the
  SDK's relay (`novacomd`) purge, so a window of 0 can be tried without waiting a week:
  after removing the webCal test account, `purge {"window":0}` removed 245 deleted objects
  (its 28 events among them) and left the live ones.

## Not yet

`getProperties` doesn't exist on the TouchPad either. Not built: `compact`, `dump` and
`load`, quotas, the space check, `putPermissions` for types other than `db.kind`, db8's
collation beyond Java's `Collator`, and the system kinds other services fill (the media
indexer's `com.palm.media.*`, which Papyrus reads before its file picker).
