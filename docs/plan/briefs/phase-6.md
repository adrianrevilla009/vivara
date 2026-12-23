# Phase 6 briefs

## Step 6.2: photo-analysis

Goal: a photo or a sentence becomes foods that a person can confirm.

Acceptance criteria:
1. Without the consent for health data nothing is asked or kept; taking it back removes everything.
2. The photo loses its metadata and is gone when the answer is there.
3. A question is asked of the model at most three times, never inside a transaction, and not by two workers at once.
4. The last question of a day or a month can be taken once. What failed does not count, and the same question again
   costs nothing.
5. A model that costs money is not asked when the month's budget does not cover its highest price.
6. What the person changed is kept once and published without saying what it was.
7. Nobody else sees any of it, in any tenant.
8. Both models are tested against servers that imitate them, including refusals, limits and broken answers.

## Step 6.3: web app

Acceptance criteria:
1. Nothing reaches the diary before the person confirmed it. Weight and food can be changed, foods left out.
2. A sentence corrects the answer.
3. When only some foods could be logged, trying again does not log the others twice.
4. English and Spanish, no axe violations, phone first.

## Step 6.4: evaluation

Acceptance criteria:
1. The set, the way of counting and the report are in the repository; anybody can repeat the run.
2. The report has names, weights, seconds, tokens and what a scan would cost at a paid model, and it compares the weights
   with a guess that needs no model.

## Step 6.5: exit gate

Acceptance criteria:
1. On k3d a person takes a photo, corrects it with a sentence, confirms, and sees it in the diary.
