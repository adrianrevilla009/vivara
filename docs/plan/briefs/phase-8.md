# Phase 8 briefs

## Step 8.2: exercises, workouts, records

Goal: people write down what they did and see that they get better.

Acceptance criteria:
1. Exercises for everybody have a name in English and Spanish; a tenant adds its own, which no other tenant sees.
2. A workout holds sets; each set says what counts in its exercise (weight, repetitions, time or distance).
3. Logging answers which records are new. Changing or deleting a workout changes the records with it.
4. The same request twice is one workout.
5. Nobody but the person reads a workout, staff included. Row-level security holds this without the application.
6. Nothing is written without the consent for health data.

## Step 8.3: programs, workouts of the day, leaderboards

Acceptance criteria:
1. Staff with `training:manage` write programs and give them to people. Changing a program changes nothing for who has it.
2. Staff see how many sessions somebody did, and nothing of what they did.
3. A workout of the day is scored by time, rounds, repetitions or weight; HYROX keeps the time of each part.
4. Nobody is on a leaderboard before they chose a name for it. Turning it off, withdrawing the consent, or leaving
   the tenant hides all their results at once. The database holds this, not the page.
5. Equal results have the same rank; finished counts before not finished, and as written before scaled.

## Step 8.4: figures and files

Acceptance criteria:
1. One figure for each day and kind; impossible ones are refused.
2. Exports of Apple Health (zip or XML), FIT and GPX files are read while they arrive, up to 200 MB, and never stored.
3. The same file twice changes nothing. A newer export adds only what is new.
4. What was noted by hand stays. Steps that a phone and a watch both counted are not added up.
5. A file with entities, a zip that grows without end, or a broken one ends in a clear answer.

## Step 8.5: web app

Acceptance criteria:
1. Log, change and delete workouts, follow a program, note results, note figures and send a file, on a phone and a computer.
2. A timer for "for time", AMRAP, EMOM and intervals that stays right when the page was in the background.
3. The calendar shows classes, appointments, training and meals of a week, and says when a part of it is away.
4. English and Spanish, no axe violations.

## Step 8.6: exit gate

Acceptance criteria:
1. On k3d: consent, workouts and records; a program from a coach; a workout of the day with a leaderboard that shows only who
   wants it; a file sent twice; and nobody left on the leaderboard after the consent was taken back.
