# Bid API (mock)

The mock server in `server/` stands in for Purple Wave's bidding service. It stores everything in memory, so restarting it clears all data.

Base URL: `http://<your machine>:4000` (from the emulator, `http://10.0.2.2:4000`)

All request and response bodies are JSON. Money is in US dollars.

## Signing in

### `POST /auth/login`

```json
{ "username": "demo-bidder" }
```

Response `200`:

```json
{ "accessToken": "at_…", "refreshToken": "rt_…", "expiresIn": 600, "bidderId": "bidder_1001" }
```

`expiresIn` is in seconds. Send the access token as `Authorization: Bearer <accessToken>`.

### `POST /auth/refresh`

```json
{ "refreshToken": "rt_…" }
```

Response `200`: a new token pair, same shape as login. **Refresh tokens are single use**: once one has been exchanged, using it again returns `401 { "code": "INVALID_REFRESH_TOKEN" }`.

Any authenticated endpoint returns `401 { "code": "TOKEN_EXPIRED" }` when the access token is missing or expired.

## Items

### `GET /items/:id`

```json
{
  "id": "lot-4471",
  "lot": "4471",
  "title": "2016 John Deere 333G Compact Track Loader",
  "location": "Hays, KS",
  "currentBid": 41250,
  "minNextBid": 41500,
  "highBidder": "bidder_2002",
  "closesAt": 1796064373135,
  "status": "open"
}
```

`closesAt` is epoch milliseconds. `status` is `open` or `closed`. There is one item: `lot-4471`.

**Soft close:** a bid accepted in the last 2 minutes pushes `closesAt` out to 2 minutes from that bid.

## Bidding

### `POST /items/:id/bids` (authenticated)

```json
{ "amount": 41500 }
```

Response `201`:

```json
{ "bidId": "bid_3666de558b", "itemId": "lot-4471", "amount": 41500, "status": "accepted", "highBidder": true }
```

A bid must be at least `minNextBid`. A bidder who is already the high bidder may bid again; that raises their own bid.

Errors:

| Status | `code` | Meaning |
|---|---|---|
| `400` | `INVALID_AMOUNT` | Amount missing, zero or negative |
| `401` | `TOKEN_EXPIRED` | Access token missing or expired. Nothing was saved. |
| `409` | `OUTBID` | Amount is below the current `minNextBid` (someone got there first). The response includes the new `minNextBid`. |
| `409` | `AUCTION_CLOSED` | Bidding has ended |
| `503` | `UNAVAILABLE` | Temporary failure. Nothing was saved. |

Error bodies look like `{ "code": "OUTBID", "message": "…", "minNextBid": 41750 }`.

**Optional header `Idempotency-Key: <string>`.** If the server has already processed a bid from this bidder with the same key, it does not place another bid. It returns the original result instead (`200` instead of `201` for an accepted bid) with `"replayed": true`. Keys are kept until the server restarts.

### `GET /items/:id/my-bids` (authenticated)

Every bid the server has accepted from the signed-in bidder on this item, oldest first:

```json
[{ "bidId": "bid_3666de558b", "amount": 41500, "idempotencyKey": "…", "receivedAt": "2026-11-30T18:16:14.454Z" }]
```

## Live updates

### WebSocket `ws://<host>:4000/items/:id/live?token=<accessToken>`

The server sends JSON text messages. The first message is always the current price.

| `type` | Fields | When |
|---|---|---|
| `price` | `currentBid`, `minNextBid`, `highBidder` | On connect and after every accepted bid |
| `outbid` | `amount` | Sent only to the bidder who just lost the lead |
| `extended` | `closesAt` | A late bid triggered the soft close |
| `closed` | `winner`, `finalBid` | Bidding ended |
| `promo` | `title`, `body` | Marketing message, once per bidder per server run |
| `tick` | `serverTime` | Every 2 seconds |

The token is checked only when the connection opens. Under the `cellular` and `closing` profiles the server drops the connection without a close frame every so often, as a phone losing signal would.

## Inspecting what the server received

These are never affected by the simulated network problems.

### `GET /bids`

Every bid the server has accepted, from every bidder, plus:

- `bidsAgainstSelf`: bids placed by someone who was already the high bidder (they raised their own price), with details in `bidsAgainstSelfDetail`
- `idempotencyKeysSeen`: how many distinct idempotency keys the server has stored

### `POST /admin/reset`

Starts the auction over: original price, new closing time, no bids.

### `GET /health`

Returns the current network settings.
