# GooseFlix app (fork of Wholphin)

Read **FORK.md** first: it lists everything this fork changes, where the work lives and how
releases reach TVs and Google Play. Then **HANDOFF.md** for where things stand (open threads,
decisions waiting on the owner), and **CHANGELOG-GooseFlix.md** for what each release carried.

## Starting a session

1. **`gooseflix` is the fork's main branch.** Start your session's branch from
   `origin/gooseflix`, not `main`, which is still upstream Wholphin's code.
   - Every push builds a release named after its branch. Scuffed installs the **`gooseflix`**
     release on the TVs, so a session branch's build is a test build nobody gets automatically.
   - **To ship**, merge or fast-forward your branch into `gooseflix`; it reaches every sideloaded TV
     within ~15 minutes of CI finishing. Do that when the owner asks to ship or deploy.
2. **Check open app issues** in the GooseFlix repo (titles start "App: "), via GitPilot or GitHub:
   `curl "https://pilot.grit.bot/api/issues?repo=GooseFlix&state=open" -H "Authorization: Bearer $GITPILOT_API_TOKEN"`.
3. GooseFlix's own conventions (deployment window, credentials, plan-first) are in the GooseFlix
   repo's `.claude/GooseFlix.md`, and they apply here too.

## Working

- Build and test with `-PforkBuild`, which sets `BuildConfig.GOOSEFLIX`. Run targeted tests
  (`--tests '*Name'`): the full suite is slow enough to time out.
- A test file can hold several test classes, and `--tests` matches class names, not files:
  `StreamChoiceServiceTest.kt` has ten (`StreamChoiceServiceTest`, `TestStreamChoiceService*`,
  `KeywordMatchingTest`), so use `--tests '*StreamChoiceService*' --tests '*KeywordMatchingTest'`.
  Check the test count in `app/build/test-results` matches what you expect.
- Don't use `pkill -f` with a pattern that matches your own shell command; it kills the shell.
- Keep fork code in its own files and gate small edits to upstream files on `BuildConfig.GOOSEFLIX`.
  New proto fields are numbered 500+. See FORK.md, Conventions.
- **When a fork feature lands, add it to FORK.md** in the same commit.
- **CI only compiles** (it runs no unit tests), so run the tests for what you changed locally
  before shipping. If this sandbox can't download Gradle dependencies (Maven Central has
  answered 429 here), say so and let CI's compile be the check, rather than claiming tests ran.
- `git log origin/gooseflix` and `git push origin HEAD:gooseflix` are ambiguous because the
  rolling release's tag is also called `gooseflix`. Use `refs/heads/gooseflix` and
  `refs/remotes/origin/gooseflix`.
- A shallow clone gives wrong version names and codes: `git fetch --unshallow origin` and fetch
  upstream's tags (FORK.md, Build).
- **Before shipping, check FORK.md is complete:** run `git log --no-merges --oneline refs/remotes/origin/gooseflix..HEAD`
  and make sure every feature or behaviour change in that list has its line in FORK.md. Fixes to an
  existing feature update that feature's line.

## Shipping

- A push builds a signed release in CI (about 15 minutes). The release title carries the version.
- Sideloaded TVs: Scuffed installs the `gooseflix` release and serves the update feed. Shipping is
  fast-forwarding `gooseflix` (FORK.md, Shipping); there's no other deploy step for the app.
- After a ship, add the release to `CHANGELOG-GooseFlix.md` (version from the release title).
- Google Play: the owner uploads `app-appstore-release.aab` in Play Console (Closed testing → Alpha).
  Play needs minSdk 24 and the same signing key, both already set.
- Never put the Jellyfin API key, the review account's password or any token in a file or commit.
