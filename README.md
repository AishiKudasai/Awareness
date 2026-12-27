# MLBB Map Awareness AI - Phase 1

Status: source written; compiled only via GitHub Actions (see Actions tab).

## Open and build
1. Android Studio (Ladybug or newer), JDK 17.
2. File > Open this folder. Accept the Gradle sync; Android Studio supplies the wrapper
   jar (only gradle-wrapper.properties is included here). If it offers an AGP/Gradle
   upgrade, accept it. Versions used: AGP 8.9.1, Gradle 8.11.1, Kotlin 2.1.0.
3. Run on the Vivo V60 Lite 5G (USB debugging on), or Build > Build APK(s) for a debug APK.

## Phase 1 test checklist (please report results)
- [ ] Project syncs and compiles.
- [ ] Dashboard opens; shows Overlay permission and Capture status.
- [ ] Start > overlay permission screen > back > Start > notification prompt (Android 13+)
      > system screen-capture dialog (choose entire screen).
- [ ] Persistent notification appears; radar floats at right of screen.
- [ ] Radar title bar drags; "-" minimizes; "x" stops everything.
- [ ] Frames counter on radar and dashboard keeps increasing.
- [ ] Notification "Stop" and dashboard Stop both remove radar and notification.
- [ ] Switch to MLBB (landscape): radar stays on top, frames keep counting.

## Not in Phase 1
No detection, tracking, alerts, settings, OpenCV or Room yet. The radar deliberately draws
no indicators because nothing is detected.

## Phase 2 (minimap recognition)
- Vision core (`vision/`) is pure Kotlin: HSV masks, blob finding, ring/disc shape checks.
  Verified with synthetic minimaps (8 checks: rings, gapped rings, noise, lines,
  oversized/tiny blobs, wrong colours, objective-region counts, calibration scaling).
- NOT verified: real MLBB screenshots. Colour ranges and size limits are starting guesses
  and will likely need tuning (sensitivity slider first).
- Calibration: start capture, open MLBB, tap SNAP on the radar, then Dashboard > Calibrate minimap.
- Turtle/Lord regions are unverified estimates; objective awareness is region-based
  (counts visible indicators inside the region). No objective icon recognition yet.
- Automatic minimap detection is intentionally not implemented (cannot be made reliable
  without reference data); the preset comes from the 1536x694 reference coordinates.

## Phase 3 (tracking)
- `tracking/`: pure Kotlin. Indicator tracks with stable ids, observation history, smoothed
  observed position, least-squares movement direction/speed, separate position and direction
  confidence (both null until 3 observations exist).
- A new indicator must be seen in 2 consecutive analyses before it is reported.
- Not seen => RECENTLY_LOST (<=0.6 s, or <=1.5 s if another indicator overlaps it) then
  UNOBSERVED. The last OBSERVED position is kept and never extrapolated. Expiry after 90 s.
- An unreadable minimap frame changes nothing (no false "missing" states).
- A track is an indicator trail, not a hero identity; reacquired tracks are flagged.
- Verified with 13 simulated-sequence checks (motion, crossing, flicker, disappearance,
  reappearance, overlap, false positives, team cap, retention). Not verified on real gameplay.
- The player's own indicator is not yet distinguished from allies (planned later).
- Missing-enemy alerts and trail drawing arrive in Phase 4/5.

## Phase 3b (detector rebuilt from a real screenshot)
Real-screenshot finding: the original colour-blob detector reported TOWER icons (and could
report bases and objective pits) as heroes. Hero icons are circular portraits, so recognition
is now geometric (`vision/HeroIconDetector.kt`):
1. Sobel edges + circular Hough voting over the hero radius range.
2. Verification: edge coverage around the circle and portrait-like detail inside
   (flat discs and towers fail).
3. Team is classified separately from the rim colour (red ~hue 351-3, blue ~hue 192-206,
   measured on a real minimap). If no clear team rim is found the icon is reported as
   H? (hero icon, team unknown): no team is claimed.
- Minimap box and Lord/Turtle regions were re-measured on the real 2392x1080 screenshot.
  Lord marker is top-left, Turtle marker bottom-right (verify the orientation on your side).
- Verified on the real crop: exactly one hero icon (the player's) at the right place, zero
  enemy/ally claims, at two sensitivity levels. About 14 ms per analysis on a desktop JVM.
- NOT verified: actual enemy/ally hero icons (none were visible in the screenshot), so team
  classification is validated only on synthetic icons. Your own icon is not yet told apart
  from other heroes. Detected position can be off by up to ~2% of the map width.

## Phase 3c (calibrated on two real screenshots with all icon types)
- Rim colours measured on real icons: ENEMY = pink-red (hue ~330-360), ALLY = blue (~190-210),
  SELF = green (~120-160). SELF is the player's own icon (seen at the fountain, ring cut by the
  map edge). A rim matching none of these is reported as H? (no team claimed).
- Analysis runs at half resolution (positions are normalized, so results are unchanged):
  143 ms per analysis on the phone before; about 5 ms on a desktop JVM now.
- Thresholds come from the data: all 7 real hero icons scored >= 3.34, every decoy (towers, bases,
  jungle markers, Lord/Turtle markers, pits) <= 2.46. Regression tests use both real crops
  (`app/src/test/resources/real_minimap_0*.png`).
- Limits: two screenshots only; hero icons at the very edge of the map may be missed or
  classified less confidently; team classification needs the rim colour to wrap around the icon.

## Phase 4 (movement history on the radar)
- Trails: a thin line through the ACTUAL observed positions of each indicator, fading into the past.
  Yellow arrows remain movement ESTIMATES.
- Not visible now: a dashed ring at the LAST OBSERVED position with the time since it was seen
  (e.g. "E12 5s"). It marks where the indicator was, not where it is: nothing is extrapolated.
  The footer lists up to 3 unseen enemies ("Unseen: E12 5s").
- Settings (Calibrate minimap > HISTORY): forget unobserved indicators after 10-180 s (default 90),
  trail length 5-60 s (default 20). Changes apply to a running capture within about a second.
- Known miss (kept as a documented test): a hero icon mostly covered by other icons is not detected,
  e.g. the player's icon under three enemies (real screenshot 3). Its track, if it was seen before,
  stays on the map as a dashed last-seen marker. Missing-enemy ALERTS come in Phase 5.
- Verified: 3 more tracking checks (trail contents, lost-track trail, live expiry change) and a
  third real minimap (3 enemies found, nothing else). Radar drawing is not compiled/run here.

## Phase 4b (overlapping heroes, class flicker, trail visibility)
Reported from a real match: heroes close together were missed, one hero kept splitting into
"E12" and "H?13", and the enemy trail was hard to see.
- Detection: icons partly covered by a neighbour score lower on outline strength (real example 2.58
  vs the 2.85 cut-off). A second route now accepts mid-range circles (score >= ~2.2) ONLY if the rim has a
  definite team colour wrapping round the icon. Decoys that score similarly (purple jungle pins) have no
  such rim; decoys that look like a blue rim (the pits) score <= 1.75. Validated on four real frames.
- Tracking: association is now joint across classes. A track keeps its class when the rim colour is
  briefly unreadable and is upgraded from UNKNOWN when a definite class is seen. Enemy/ally/self are
  never merged. A covering icon of any class counts as possible overlap for a lost indicator.
- Trails: drawn on top of the rings, thicker, brighter, with a dark outline and a dot at the start.
- Known limits: two icons almost exactly on top of each other (centres closer than ~1.4 icon
  radii, e.g. a doubled ring) are counted as ONE; a hero whose outline is mostly covered (real frame 3:
  the player under three enemies) is still missed, and its rim colour is contaminated by the neighbours'
  rims, so it cannot be safely recovered without more samples.
- Verified: 4 real frames, synthetic icons, 20 tracking checks. Radar drawing is not compiled/run here.

## Phase 4c (ghost markers, enemy-only role trails, covered enemies)
Reported from a real screenshot at game time 00:26 showing markers "seen 45 s ago": leftovers from before
the match (loading screen / previous game) that were never cleared.
- Minimap validation: a crop must have detail AND a blue base zone in one corner with a red one in the
  opposite corner (5 of 5 real minimaps pass; 0 of 37 random screen patches). Loading screens/menus are
  not analysed, so they create no tracks.
- After more than 5 s without a readable minimap all tracks are cleared when it returns.
- Unobserved allies / player / unclassified icons are forgotten after 3 s and never drawn as ghosts.
  Only ENEMIES keep a last-seen marker (default 90 s, configurable).
- Trails: ENEMIES only (your own trail is gone). Lines join consecutive observations only (no more long
  lines across the map after an indicator reappears elsewhere). Labels are drawn last on a dark backing.
- Roles: each enemy's role (GLD / MID / EXP / JGL / ROM) is ESTIMATED from where it has been seen
  (outer lane top-left = EXP, bottom-right = Gold, diagonal = Mid, interior = Jungle, 3+ areas = Roam),
  needs ~8 observations, trail and label are colour-coded, and "Unseen:" lists the role of each missing
  enemy. A trailing ? means the guess is not firm. This is NOT read from the hero icon (no hero
  recognition yet). If your map has the lanes the other way round tick "Swap EXP / Gold lane sides".
  Lane boundaries are measured approximations.
- Covered enemies: an icon whose outline is mostly hidden by another icon is accepted only with a clean
  full-circle rim of one team colour (real example: score 1.49, rim 12/12 sectors; decoys <= 0.83 rim
  confidence). Tuned on five real frames.
- Verified here: synthetic icons, five real minimaps, 24 tracking checks. Radar drawing and the
  calibration checkbox are not compiled/run here.

## Phase 4d (accurate arrows, smooth radar)
- Direction arrow: the 2.5 s average (which kept pointing the old way after a turn) is replaced by a
  constant-velocity Kalman filter per indicator (`tracking/MotionFilter.kt`). It follows turns quickly,
  ignores jitter, and its covariance gives the direction confidence (the angular error it implies).
  Simulated noisy tracks (5 and 10 analyses/s): ~6-8 deg error at the 90th percentile for typical speeds,
  a reversal is followed in ~0.6-0.7 s, ~1 false arrow per 200 stationary heroes. Parameters were chosen
  from a sweep (acceleration 0.25 was far too jumpy; 0.04 chosen). After a gap of more than 1.5 s the old
  velocity is discarded.
- Arrow: length shows speed, opacity shows confidence, hidden when direction cannot be told from jitter.
  Labels carry a compass arrow (up = N) when the direction is reasonably certain.
- Smoothness: analysis now runs every 100 ms by default (was 200 ms; new setting key so existing installs
  pick it up; range 50-1000 ms). Rings, arrows and angles ease toward the latest filtered position every
  display frame (~70 ms time constant) and the view only redraws while something is moving. Easing blends
  real observations; nothing is extrapolated ahead of what was seen.
- Not measurable here: on-phone frame rate, battery use at 10 analyses/s (analysis took ~29 ms per frame
  on the phone, so roughly 30% of one core at 100 ms), and how the arrows feel in a real fight. Real tracking
  noise on the phone is unknown: the filter assumes ~2 px jitter on the 340 px minimap.
- The arrow shows recent movement, not intent.

## Phase 4e (enemy-only arrows)
- Movement arrows and the compass glyph in labels are now shown ONLY for enemies that are visible, moving
  and have a reasonably certain direction (`tracking/ArrowPolicy.kt`, tested). The player, allies and
  unclassified icons never get an arrow.
- Measured on simulated tracks: after an enemy stops, the arrow vanishes after about 0.4 s (slow walker)
  to 0.9-1.0 s (fast mover) at 10 analyses/s. The delay is the filter making sure it is a real stop
  and not a wobble; a faster cut-off would make arrows flicker while heroes walk.

## Phase 5 (threat intelligence)
Package `intelligence/` (pure Kotlin, 10 simulated-fight checks):
- PlayerLocator: your position comes ONLY from your own icon (green rim), seen now or lost for at most
  1 s. Without it nothing distance-based is judged and the radar says "THREAT UNAVAILABLE".
- ApproachDetector: a visible ENEMY is "approaching" only if it is moving, its direction is reasonably
  certain, and its heading points at you: ENEMY_APPROACHING (within 25 deg, closing >= 0.03/s, within 0.35 of
  the map, direction confidence >= 0.6), POSSIBLE_APPROACH (within 40 deg, closing >= 0.015/s, within 0.5),
  TOWARD_YOUR_LANE (its current heading, extended 8 s, reaches the region you are in). A standing enemy,
  one moving away, or one that is merely close is never reported. Candidates must hold 300 ms and are kept 1 s.
- MissingEnemyMonitor + events: an enemy that stays out of sight raises ONE information event, and one more
  when it is visible again. A missing enemy is never an approach, and at most adds a little caution
  ("ENEMIES MISSING NEARBY", level LOW, location unknown).
- GankDetector: score from enemies approaching/near, recently vanished enemies near you and allies next to you.
  HIGH needs several enemies heading at you and more of them than you plus your nearby allies; MEDIUM
  for one clear approach; LOW otherwise. LOW says it is not a guarantee of safety. The explanation
  and a confidence band (null when there is no directional evidence) are included.
- Events: CRITICAL (HIGH with several visible enemies), WARNING, INFORMATION; duplicate prevention
  (same level+headline repeats only after 10 s, 6 s for HIGH), a level must hold 300 ms, rises always pass.
- Radar: coloured threat line + explanation, dashed line from each approaching enemy to you, label
  "E4 MID ->YOU 4s" (estimated seconds to reach you if its speed and heading do not change).
- Measured in simulation: an enemy walking at you is flagged about 1.1 s after it starts moving, once its
  direction is established; ETA counts down correctly; one alert for the whole approach.
- NOT done: sound, system notifications and alert history (Phase 9); gank "intent" is never claimed;
  thresholds come from simulation, not real fights, and need tuning on real matches.

## Phase 5b (found from real death / kill / enemy-nearby screenshots)
- BUG fixed: right after a kill your own icon loses its coloured ring (dark outline, two tiny status marks).
  The tracker merged such an unclassified icon into a nearby enemy track, so the radar drew a red enemy
  ring and "E5 MID" on YOU (reproduced on the real pixels; see `RealSequenceSelfTest`, which also has a
  control showing the bug returns when the new check is off).
- Fix: heroes are now also recognised by PORTRAIT (`vision/Appearance.kt`: mean colour in a 3x3 grid inside
  the portrait). Measured on real icons: same hero <= 0.053 apart (typically < 0.034, even partly covered
  or without its ring: 0.018), different heroes >= 0.063 (typically > 0.076). Tracks learn their portrait;
  an icon whose portrait is clearly different (> 0.09) is never matched to that track; close portraits are
  preferred in ties. Your ring-less icon stays YOU, so the threat analysis keeps working.
  Limits: tested on four distinct heroes only; two very similar portraits can still be confused; icons cut
  by the map edge have no portrait. The portrait is NOT used to look up a hero name or role.
- "Enemy right next to you" is no longer plain LOW when it just charged at you: an enemy that was approaching
  in the last 5 s and is now within 0.12 of you is ENEMY ENGAGING (MEDIUM, label "CLOSE"). An enemy that
  merely stands near you (never approached) stays LOW "ENEMY NEARBY": distance alone still never alerts.
- "THREAT UNAVAILABLE" now says your icon is not visible (dead or covered).
- Real frames added as tests: death (enemy only), kill (ring-less player), near (player + enemy overlapping).

## Phase 5c (crowded fights, dashes, "everyone is JGL")
Reported from real frames of a Turtle fight (5 enemies + allies stacked, same portrait on many heroes):
- Dashes/blinks: the "same indicator" gate allowed only ~0.05 of the map per frame, so a dash looked like a new
  hero (ring vanished, then re-confirmed after a few frames). The gate is now 0.10 + 0.35 x dt (about 0.13 in
  one 100 ms frame). Nearest-first matching, class and portrait checks keep close heroes apart. A longer
  jump (e.g. 0.14 in one frame) is still treated as a new hero.
- Ring lag: the ring is drawn at the latest OBSERVED position with a 40 ms ease. Before it used the motion
  filter's position, which is tuned for a clean arrow and lags exactly when a hero accelerates. The filter
  still drives the arrow direction. Remaining latency is capture + analysis (about 30-60 ms) + the
  analysis interval; set it to 50 ms in the calibration screen for the least delay (more battery).
- Roles: assigned to the enemy team AS A WHOLE (at most one GOLD/MID/EXP/JUNGLE/ROAM; a hero that loses a
  contested role gets none; a contested role shows "?"). A lane/jungle role needs >55% of ~3 s of crowd-free
  sightings; sightings in the jungle or mid area with 3+ icons within 0.2 (fights, objectives) are ignored,
  lane sightings always count; memory is about 2 minutes.
- Team size: never more than five enemy tracks (and one YOU), also when icons first seen without a team
  colour are later recognised as enemies; the least valuable tracks (out of sight longest) go first.
- Radar: with more than four indicators on the map, labels shrink to "E16" (role colour still shows the
  role) and ally labels are hidden, so a fight does not bury the minimap in text.
- Verified on real frames: 00:52 (you alone), 02:48 and 03:16 (crowded fights: 5 enemies + an ally found, no
  false detections); a 9 s crowd sequence keeps ids stable and gives roles only to the lone enemy.
- Not verified: how this feels on the phone. Allies covered by other icons in a fight are still not seen.
