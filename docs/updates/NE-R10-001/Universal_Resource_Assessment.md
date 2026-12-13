# Universal Resource Assessment — R10, 13.12.2026

## Owner requirement and design decision

All YouTube/Morphe endpoint changes and service-specific response rules are scoped to that profile. A single shared resource assessment and search engine must also serve other services. Prefer reusable protocol/content validators and declarative versioned resource contracts over one search algorithm per domain.

## Layers and semantics

1. **Service profile:** explicit trusted catalog identity/version, exact method/URL/protocol, required/optional role and coverage group, authentication policy, expected response, bounded size/time/rate, qualification reference. No service inference from display name, shared host, CDN or arbitrary imported test ID.
2. **Protocol adapter:** reusable DNS, TCP, TLS, HTTP and future independently qualified QUIC/application-protocol observations. Keep existing execution and route safety checks. An HTTP root is not a DNS or QUIC test.
3. **Content validator:** reusable typed contracts (bounded sample, image prefix vs full decode, strict structured response with object identity, future service-specific validators). No raw response, credentials or private endpoint data in durable evidence.
4. **Assessment:** separate invalid execution, transport failure, HTTP rejection, HTTP sample only, unverified content, verified prefix and verified schema. A schema match is not proof of entire application functionality. Preserve failure stage/reason and all planned trials.
5. **Qualification and Evidence Gate:** compare on qualified reference and target route, under matched contract revisions and frozen budgets. An unknown or unqualified contract never silently becomes a production success; no denominator shrink or promotion by diagnostic PASS. Disallow false comparison across incompatible catalogs; historical reports remain immutable.
6. **Production scoring and N.A.E.:** one scorer and search runner consuming qualified observations, with per-function coverage, repeatability, latency, role and completeness, not a separate algorithm per service. Partition Memory evidence by service/contract/catalog/network and scoring revision; transfer only explicitly qualified hypotheses.

## Current implementation boundary

Commit d7a1f0103a54ed052eed7739f0084e17bd8113ca adds pure shared ResourceHttpAssessment in lab and uses it from the BT17 diagnostic collector. Exact profile+target ID+URL+category+kind bindings select only the two existing YouTube/Morphe content contracts (RYD structured schema and JPEG prefix). Explicit pinned Telegram (19 roots) and Discord (10 roots) diagnostic profiles reuse the same collector and generic HTTP assessor; no YouTube-specific validators, categories or attribution. The Android adapter can accept a trusted profile, but public BT17 registry/UI still selects YouTube/Morphe by default; other profiles are not yet user-selectable. No arbitrary URL import or new automatic traffic. Added offline cross-profile leakage/identity and generic collector tests. Full CI has not yet been run on this WIP. Existing production catalogs, scorer5, NAE11, Memory format, Evidence Gate, and frozen plans are unchanged. Existing 1868 CI source is unchanged and separately tracked.

## Next implementation gates

- Validate current WIP and expose explicit allowlisted service selection with consent, appropriate per-profile budget, stable versioned report identities, and legacy BT17 compatibility.
- Qualify functional contracts for each service with independent reference observations and rate limits. Root-only diagnostics are not production functionality evidence. Do not copy YouTube assumptions to others.
- Introduce versioned resource-plan contract identity and evidence/Memory compatibility migration before any production scoring change; retain historical scores. Integrate both creation and improvement modes and test cross-service isolation and matched-budget comparisons.
- Provide safe generic fallback for user resources, explicit capabilities, no unqualified protocol inference. Add other factory services incrementally. DNS/QUIC and full application operation still require separate qualified adapters.
- Extend BT15 with cross-profile and contract-revision contamination negatives. No algorithm promotion based on fixture success alone.

Acceptance: identical generic assessment of comparable observations across services; exact scope isolation; no false application-success inference; no changed legacy evidence; no scoring or Memory write from diagnostic-only probes; validated real-service contracts before production promotion.


## Build 1869 wiring (WIP)

Owner requested next APK with latest work. 1868 exact source38f20a98 CI49127344400 SUCCESS but not signed/distributed; skip that intermediate delivery. Reserve build1869, previous actually distributed1867. 1869 contains all 1868 content/report fixes plus shared ResourceHttpAssessment, exact YouTube/Morphe content bindings, and explicit standalone user-selectable BT17 YouTube/Morphe (64 probes/524288 application HTTP bytes), BT17-T Telegram (38/311296), BT17-D Discord (20/163840). Registry1.15.0, legacy BT17 action preserved; separate allowlisted actions and pinned factory assets; no arbitrary URL or mixed audit imports, explicit runtime consent for all. No automatic network audit or production catalog, scoring5, algorithm11, worker or Memory changes. Tests added for per-profile budget/action binding, default no-consent block, no Memory, cross-profile isolation, diagnostic archive export; update UI factory contract to21 entries. New full CI pending. No APK1869 signed or issued yet. Generic HTTP diagnostic outcome is not complete service functionality; independent reference and production contract qualification/migration remain open. MASTER_01 unchanged 24 PARTIAL (19 NOT_RUN,3 FAIL,2 BLOCKED).
