# GooseFlix app: handoff

Where things stand, for the next session. Snapshot of **2026-12-09**; update it when you hand
off again. FORK.md is the record of what the fork does, CHANGELOG-GooseFlix.md what each release
carried; this file is what's in flight and what's waiting on whom.

## People and sessions

- **Scott (sti)** owns everything and decides. He approves server-side merges with a tap on
  "Steve" cards, and says "ship" for app releases.
- **Director** (cloud session) coordinates the server side: Scuffed, Jellyfin, Jelly, the backup
  server. **GooseFlix-IM** (issue manager) triages and writes work orders.
- **Work sessions** on the boxes (Jelly; Scuffed on the GitPilot box) are run by Scott himself.
  GitPilot can't message them, so the text for them goes through Scott or on the issue.
- **This app session** has the GitPilot inbox `GooseFlix-App`. To ask the Director for
  something, post the details on the GooseFlix issue and send a one-line pointer:
  `POST https://pilot.grit.bot/api/messages` with `{"to":"Director","from":"GooseFlix-App",...}`;
  `priority: "now"` rings its doorbell. Replies arrive in the inbox
  (`GET /api/messages?to=GooseFlix-App`). See the GooseFlix repo's CLAUDE.md, Director Workflow.

## Released

- **Latest release:** v1.1.2-135 (2026-12-09), the Identify follow-up (fill from the folder name,
  no ids, search on open). The docs commit after it (this file, FORK.md, CLAUDE.md, the
  changelog) ships as a build of its own with no app changes.
- The branch `claude/tender-johnson-wqvwci` has been fast-forwarded into `gooseflix` at every ship.
- **Unit tests written in the last rounds have not run.** This sandbox couldn't download Gradle
  dependencies (Maven Central 429), and CI only compiles. Run these first if your sandbox can
  build: `--tests '*FailoverRulesTest' --tests '*ReviewsServiceTest' --tests '*SearchGroupsTest'
  --tests '*IdentifyViewModelTest' --tests '*HoldBackToHomeTest'`.

## In flight

### Failover to the backup server (GooseFlix #1733)
- **The app side is shipped** (v1.1.2-126 on): detection, switch to jellybean, resume, banner, five
  healthy minutes then back when idle, and Settings → More → Test backup server.
- **Scuffed's `POST /api/gooseflix/backup-login` is live** (Quick Connect approval).
- **Accounts:** sti's jellybean account is synced. Everyone else's is phase 3 (S1), with the
  Director. Same password on both; resets through Scuffed set jellybean too. The nightly
  password-hash copy waits on a Jelly → Scuffed channel and Scott's security review.
- **Watch state** prod → jellybean every 15 min (decided). Not built yet.
- **Problem:** jellybean's TorBox mount has been down since the GitPilot box crashed on 12-01.
  A dead NTFS junction at `D:\TorBox` blocks it; the approved fix is `rmdir` without `/s`, then
  start service 32 (on #1733). Until then jellybean's TorBox titles don't play.
- **Later phases:** jellybean's real libraries (phase 2), then Movies/TV/4K into TorBox (phase 5).

### Reviews (#1773)
- **Done.** App rows shipped. Scuffed endpoint live (PR #1775): Trakt with Scott's key, TMDB
  fallback, AniList for anime. Restyled to Scott's taste: see-through cards, source and score
  pills, original text sizes, likes on the right.
- **Dropped by Scott:** the "Reviews (N)" jump chip, and reviews from our own users.

### Identify (admins)
- Shipped in v1.1.2-134, and Scott's follow-up in v1.1.2-135: the dialog shows the folder, fills
  title and year from the folder name, leaves the ids empty and searches on open. Folder names carry no tags (Scott). The four known
  mismatches to fix with it: Fauda, All's Fair, Ranma ½, Matlock. No "report wrong match" for
  other users (Scott).

### Subtitles drifting after a long pause on `.strm` titles
- Scott has seen it for a while, at 100 Mbps, so not the 5 Mbps change. The app does nothing
  special on a long pause; the player is just paused.
- **Suspects:**
  1. audio sync drifting after resume (passthrough), so subtitles follow the audio, not the
     picture;
  2. the TorBox connection dropping during the pause, then a restart that shifts external
     `.srt` timing;
  3. a mismatched `.srt`.
- **Waiting on Scott:** do voices still match lips, does jumping back 10 s fix it, does it happen
  with local files, and app logs taken right after it happens.

## Waiting on Scott

- **#1728 mount verdict.** The recommendation is to move the streaming libraries to the TorBox
  mount, with trickplay and chapter images off, and migrate watch history.
- **Search:** does he use the combined results layout? (The fix shipped either way.)
- **Grandmaboo library:** what she watches, only her library or hers first, her device,
  anything she struggles with.
- **Android TV launcher:** fork nejcfurh/tv-launcher under wibuf, then what it should do.
- **Episode backdrops (pinned):** only if they differ from the episode card image. Options:
  TMDB's extra stills via a Scuffed endpoint (recommended), or Jellyfin chapter images. Spoiler
  rule to decide: watched and next-up only, or all.

## Parked

- Alternative anime titles in search ("Yuru Camp" finding Laid-Back Camp), via the plugin or an
  AniList lookup.
- Reading `.strm` tracks ahead of play: dropped, since the mount replaces `.strm`.
- Remux (#1670); #1657, #1658, #1660, #1661 on hold; gapless playback; removing the MDBList
  Ratings plugin (the GooseFlix plugin must serve the provider logos first).

## Server-side threads (the Director's)

- **#1731:** 388 of 12,040 `.strm` links are dead. Re-search card; automatic recovery waits on
  the #1728 verdict.
- **#1730:** Jelly's GPU driver crash (P5000). Follow-up cards; physical check by Scott.
- **The 5 Mbps default** (v1.1.2-129) means more transcoding on Jelly's GPU. Scott chose it; keep
  an eye on it.
