# R11 — Morphe functional assessment field observations, 2026-12-14

Device-review APK R11.1878 / N.A.E. 11. Owner supplied four screenshots of library descriptions with repeat observations. One additional run per candidate, not three. Requested conditions were Wi-Fi, same video/settings, full app restart; these controls and exact video identity are not independently verified. These are owner-reported observations, not qualified automated functional evidence.

| Test | Command | Feed | Preview | 4K start | 3-minute playback | SponsorBlock | Seek | Notes |
|---|---|---|---|---|---|---|---|---|
| 1 | `-d1 -d3+s -s6+s -d9+s -s20+s -d25+s -s30+s -a1` | + | + | + | +- | + | + | Video starts with delay |
| 2 | `-d1 -s6+s -s15+s -s20+s -s30+s` | + | + | + | - | - | + | No additional note |
| 3 | `-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a1` | + | + | + | +- | - | + | No additional note |
| 4 | `-d1 -s6+s -s15+s -s20+s -s30+s -a1` | + | + | + | - | - | + | Sometimes slow video loading |

Earlier owner observations for the same candidates: playback +, +, +, +- respectively. This repeat does not confirm sustained playback in any candidate. No measured startup times, buffer events, throughput, video ID, actual resolution history, or independent route proof for these owner observations. SponsorBlock is an optional function and negative observation may reflect missing segments or service state; it must not override core playback.

Earlier standard Manual calibration export (two resources, eight candidates) showed 6/6 for every candidate, including three owner-reported nonfunctional ones. Thus this sample is not a discriminating full-app rating. Generic HTTP root-resource probes can return 3xx/4xx despite transport reaching the destination; those responses alone prove neither application functionality nor failure. Do not blanket-convert status codes to success. Preserve separate verified resource contracts and evidence scope.

## Development implications (proposal, not deployed scoring)

- Separate transport reachability, verified resource/content contracts, core functional observations, optional extensions, and evidence confidence.
- Treat start, actual playback continuity and performance as different measurements. A successful startup cannot compensate for a failed core sustained-playback criterion in a confirmed functional verdict.
- Unknown/unmeasured is distinct from failure. Instrumentation faults invalidate applicable evidence, not the underlying candidate. Optional feature negatives cannot veto core success.
- Future measurement contract: bounded and qualified startup/continuity, stalls/time-to-first-frame/observed resolution if accessible, control conditions and provenance; no raw user content or credential capture. Compare against both working and nonworking owner labels, keep calibration/validation independent, and do not infer universal weights from this tiny sample.
- Existing HTTP V5, ranking/Memory/Evolution gates remain unchanged until independently validated. No production learning from these observations. No additional long user repeat runs requested now; use existing data to specify tests first. Deadline root cause remains separate open issue.

No raw screenshot, user network identifiers, or diagnostic archive committed.

## Implemented offline owner calibration contract, revision 2

Existing revision 1 stays unchanged. `assessMorpheOwnerCalibration` separates 4K start from sustained 180-second playback, five mandatory observed functions and optional SponsorBlock. PASS/PARTIAL/FAIL/UNOBSERVED counts remain per function; one observation is accepted as descriptive only. Replayed sessions, mixed strategy/context/profile and unsupported functions rejected. No assumed numeric weights, no percentage computed from owner labels, no automated qualification or learning. Across repeat observations any core failure is explicitly retained even if another run passed; optional failure never vetoes the core. Tests use synthetic IDs and patterns observed in field runs. CI and integration pending. Qualified adapter and field proof remain future work.
