# Factory YouTube/Morphe endpoint contract audit — 1860 field evidence

Evidence: exact signed build 1860 / source 92ad958914afc086f0f30a056767fec0a3d01fe4; diagnostic report ab430f99-380e-498a-8859-a84b40025477, research session 52ae66bd-1282-4fd7-aa38-e9b0c2ca3bd0. Owner archive (7), integrity verified. Audit script exact blob 1d03c728a1cdda8d18f750af87b07c99d0d914f5 reproduced locally. The resource identities are the exported public catalog ordinals, matched to the shipped asset, not a reconstruction of private lists. The historical catalog used host-root GET targets. All rows have 46 observed target trials; counts combine raw observations in disjoint journal scopes for this session, not accepted evidence or independent direct baseline. Control-only failure excluded (1335 reported, 1334 tracked target observations). No evidence that this device's upstream network could reach these endpoints with a neutral strategy.

| Ordinal | Public factory host | Frozen role | Observed | Raw success | HTTP400 | HTTP404 | Redirect | Other HTTP | No HTTP status | REP4 | SOCKS CONNECT deadline |
|---:|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 | `youtube.com` | mandatory | 46 | 0 | 0 | 0 | 28 | 0 | 18 | 0 | 0 |
| 2 | `www.youtube.com` | mandatory | 46 | 26 | 0 | 0 | 0 | 26 | 20 | 0 | 0 |
| 3 | `m.youtube.com` | mandatory | 46 | 0 | 0 | 0 | 27 | 0 | 19 | 0 | 0 |
| 4 | `youtu.be` | mandatory | 46 | 0 | 0 | 0 | 39 | 0 | 7 | 0 | 0 |
| 5 | `youtubei.googleapis.com` | mandatory | 46 | 0 | 0 | 0 | 0 | 28 | 18 | 0 | 0 |
| 6 | `jnn-pa.googleapis.com` | mandatory | 46 | 0 | 0 | 44 | 0 | 0 | 2 | 0 | 0 |
| 7 | `signaler-pa.youtube.com` | mandatory | 46 | 0 | 0 | 17 | 0 | 0 | 29 | 0 | 0 |
| 8 | `i.ytimg.com` | mandatory | 46 | 0 | 0 | 39 | 0 | 0 | 7 | 0 | 0 |
| 9 | `i9.ytimg.com` | mandatory | 46 | 0 | 0 | 39 | 0 | 0 | 7 | 0 | 0 |
| 10 | `yt3.ggpht.com` | mandatory | 46 | 0 | 37 | 0 | 0 | 0 | 9 | 0 | 0 |
| 11 | `yt3.googleusercontent.com` | mandatory | 46 | 0 | 39 | 0 | 0 | 0 | 7 | 0 | 0 |
| 12 | `manifest.googlevideo.com` | mandatory | 46 | 0 | 0 | 24 | 0 | 0 | 22 | 0 | 0 |
| 13 | `rr1---sn-4axm-n8vs.googlevideo.com` | mandatory | 46 | 0 | 0 | 1 | 0 | 0 | 45 | 0 | 0 |
| 14 | `rr1---sn-gvnuxaxjvh-o8ge.googlevideo.com` | mandatory | 46 | 0 | 0 | 1 | 0 | 0 | 45 | 0 | 0 |
| 15 | `rr1---sn-ug5onuxaxjvh-p3ul.googlevideo.com` | mandatory | 46 | 0 | 0 | 2 | 0 | 0 | 44 | 0 | 0 |
| 16 | `rr4---sn-q4flrnsl.googlevideo.com` | mandatory | 46 | 0 | 0 | 17 | 0 | 0 | 29 | 0 | 0 |
| 17 | `rr1---sn-8ph2xajvh-5xge.googlevideo.com` | mandatory | 46 | 0 | 0 | 2 | 0 | 0 | 44 | 0 | 0 |
| 18 | `rr4---sn-jvhnu5g-c35d.googlevideo.com` | mandatory | 46 | 0 | 0 | 1 | 0 | 0 | 45 | 0 | 1 |
| 19 | `rr14---sn-n8v7kn7r.googlevideo.com` | mandatory | 46 | 0 | 0 | 0 | 0 | 0 | 46 | 46 | 0 |
| 20 | `rr16---sn-axq7sn76.googlevideo.com` | mandatory | 46 | 0 | 0 | 0 | 0 | 0 | 46 | 46 | 0 |
| 21 | `rr2---sn-hgn7ynek.googlevideo.com` | mandatory | 46 | 0 | 0 | 0 | 0 | 0 | 46 | 46 | 0 |
| 22 | `rr1---sn-xguxaxjvh-gufl.googlevideo.com` | mandatory | 46 | 0 | 0 | 0 | 0 | 0 | 46 | 5 | 9 |
| 23 | `yt4.ggpht.com` | mandatory | 46 | 0 | 39 | 0 | 0 | 0 | 7 | 0 | 0 |
| 24 | `oauth2.googleapis.com` | optional | 46 | 0 | 0 | 44 | 0 | 0 | 2 | 0 | 0 |
| 25 | `returnyoutubedislikeapi.com` | optional | 46 | 0 | 0 | 17 | 0 | 0 | 29 | 0 | 0 |
| 26 | `sponsor.ajay.app` | optional | 46 | 16 | 0 | 0 | 0 | 16 | 30 | 0 | 0 |
| 27 | `dearrow-thumb.ajay.app` | optional | 46 | 0 | 0 | 0 | 17 | 0 | 29 | 0 | 0 |
| 28 | `raw.githubusercontent.com` | optional | 46 | 0 | 0 | 0 | 43 | 0 | 3 | 0 | 0 |
| 29 | `api.aisloplist.com` | optional | 46 | 0 | 0 | 0 | 0 | 0 | 46 | 15 | 31 |
| | Total | | 1334 | 42 | 115 | 248 | 154 | 70 | 747 | 158 | 41 |

## Interpretation and safe correction order

- Only #2 and #26 produced raw success. Keep their existing contracts until independently verified; success is not a proof of all application functions.
- #1, #3, #4, #27, #28 repeatedly redirect. A redirect alone is not a verified content sample. Establish a stable documented final content target with the intended service identity before replacing the target; do not broaden blanket 3xx success.
- #5–#12, #16, #23–#25 include repeated non-success HTTP responses. Investigate actual functional path/method, expected response framing and content type. Do not interpret host-root 400/404/405 as evidence that the strategy failed the actual app function; equally, do not accept those responses as successful content.
- #13–#22 and #29 need independent baseline/availability review. Fixed CDN hostnames and expiring media URLs are not automatically stable functional targets. REP4/no-status/timeout cannot distinguish endpoint lifecycle, DNS, access policy or candidate failure from this archive alone.

## Acceptance conditions for a revised catalog (not implemented)

1. Establish a known-good reference route independently of the candidate; collect endpoint-specific observations, not just Android/CLOUDFLARE STANDARD control success. Record reference availability separately from candidate evidence. Do not turn a failed reference into a candidate failure or success.
2. Select stable public, read-only functional requests without account secrets or private session tokens; version their expected status, framing/type and sample properties. A service requiring unavailable credentials or ephemeral media requests is unresolved, not automatically successful/mandatory.
3. Validate identical request semantics on reference and candidate. Exact expected status/content required; no global acceptance of 400/404/redirects. Bounded deadlines/bytes, no automatic application.
4. Any changed frozen target/role/response contract creates a different evidence scope. Keep existing plans, historical scores and Memory intact; do not merge incomparable old and new measurements. Apply algorithm/scoring version changes only when the contract change warrants them.
5. Tests: positive real response, wrong content, redirect to wrong service, HTTP error, absent reference, TLS failure and incomplete body; physical reference check on the owner's device before promoting a new factory catalog. Use the existing runner/probe client, not a parallel scoring engine.

This is an evidence-led audit and acceptance plan, not a claim that replacement URLs were externally validated or shipped. The 1861 production patch does not change endpoints or score acceptance.


## Independent host reference collection tool (2026-12-13)

Independent tooling WIP: scripts/reference-resource-audit.py collects a bounded host-direct observation of the exact 29 public factory HTTPS root targets (pinned order, GET /, Range 0-2047, no-cache/identity, no redirect, certificate/hostname verification, no private/local addresses, max four concurrent subprocesses, six-second subprocess deadline, at most 2048 sample bytes per resource, no raw body/location/IP export). It is explicitly not Huawei, not a verified reference route, not a functional app contract, not the production Android parser, and never strategy evidence. Ten local unittest fixture tests PASS; no external collection in this container because DNS resolution is unavailable. Run on a trusted independently connected host with `python3 scripts/reference-resource-audit.py --collect > reference-root.json`; no private targets or credentials. Next compare public ordinal/status observations with field evidence, then qualify actual functional paths on a known-good reference and Huawei before any catalog/role/score change. 1863 exact Android source 51796ab17587e664e886220b5f4430e92c5fb3a9 CI49112183257 still in progress at last check; no APK issued in this tooling checkpoint. No production changes, no rerun of unchanged APK tests, MASTER_01 unchanged (24 PARTIAL;19 NOT_RUN,3 FAIL,2 BLOCKED).


## Documented functional path candidates (not promoted)

Official YouTube Data API videos.list documentation (https://developers.google.com/youtube/data/reference/rest/v3/videos/list) specifies API-key authorization for public queries; do not substitute an unauthenticated root GET or bundle an API key. Thumbnail resource docs (https://developers.google.com/youtube/data/reference/rest/v3/thumbnails) identify image URLs per resource: qualify a fixed public image object, not the image host root, before changing the catalog. Official Return YouTube Dislike fetch documentation (https://www.returnyoutubedislike.com/docs/fetching) documents GET /votes?videoId=…; its help page (https://www.returnyoutubedislike.com/help) supplies a public example ID. These are candidate request contracts only; no live response validation performed, no default catalog or role changes, no claim of functional playback from these requests. Reference-route and application function validation remain mandatory.
