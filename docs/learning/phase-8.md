# Learning note: Phase 8, training and progress

## What was built

`training`: exercises, workouts with records and progress, programs, workouts of the day, benchmarks, leaderboards, body figures
and files of phones and watches. The web app got a timer and a calendar that puts all services together.

## Concepts

- **Work it out instead of keeping it.** Records follow from workouts. If we stored them, every way to change a workout would need to
  repair them. Store a result only when working it out is too slow, and measure first.
- **Opt-in belongs next to the data.** The policy of the table asks if somebody wants to be seen. A page, an export or a new
  endpoint cannot forget to ask, because the row is not there for them.
- **Idempotent by meaning.** For a request we use a key: the same key is the same command. A file has no such key, and next week's export
  has the same days again. So we say what "the same" means: this day and kind, or a workout that begins at this time.
- **Streams for large files.** The XML of an export can be a gigabyte. A reader that walks from element to element needs a
  few kilobytes; one that loads the tree needs ten gigabytes.
- **Files are attacks too.** A small zip can unpack to terabytes, and XML can ask the server to open other files. We count
  what comes out, set limits that no real file reaches, and switch such features off.
- **Integers for amounts.** 102.5 kg is 102,500 grams. Halves and thirds never become 102.49999.
- **A clock, not a counter.** The timer asks for the time and works out where it is. Browsers slow down tabs in the
  background, so a timer that adds one each second would be late.

## Try it locally

1. `task stack:up -- training` and `task stack:up -- web`.
2. Sign in, open "Training", agree, and log a workout with sets. Log a heavier one: it says that it is a record.
3. As an administrator, publish a workout of the day and open its leaderboard. Then show your own results and look again.
4. On an iPhone, export your health data (Health app, your picture) and send the zip under "Body". Send it again.
5. `kubectl --context k3d-vivara -n vivara-training logs -l app.kubernetes.io/name=training`: nothing says what was in it.
