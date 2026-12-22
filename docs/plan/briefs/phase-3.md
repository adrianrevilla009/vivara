# Phase 3 briefs

## Step 3.2: food catalog

Goal: people find a food by name or barcode.

Acceptance criteria:
1. Search finds a food by words in Spanish or English, without accents and with a
   typing error, best match first; barcodes (EAN-8, UPC-A, EAN-13) find one food.
2. A person adds a food for themselves; with `foods:manage` for the whole tenant.
3. Tenant isolation: global foods are readable by all and writable by none; own
   foods of a person or tenant are invisible to others, in the API and the tables.
4. Nutrients are per 100 g or 100 ml; impossible values are refused.

## Step 3.3: import

Acceptance criteria:
1. A batch adds and updates global foods; a redelivery writes nothing. (Unchanged
   foods are left out by the loader, 3.4.3.)
2. An older load never overwrites a newer one.

## Step 3.4: data loader

Acceptance criteria:
1. USDA and Open Food Facts files become foods per 100 g, each with
   source, source id and licence; files are read as a stream, in constant memory.
2. A bad record goes to quarantine with its reason and does not stop the load.
3. Duplicates by barcode inside a source are loaded once; a repeated load sends only
   what changed.
4. Operators start a load and see runs and quarantine; a schedule can start them. A
   load that was interrupted can be started again; two never run at once per source.

BEDCA and AESAN wait until their reuse is settled: BEDCA asks for permission beyond
personal and educational use, AESAN states no licence. The API names them already.

## Step 3.5: diary

Acceptance criteria:
1. Log a food by grams or servings, or quick calories and macros, into a meal of a
   local date; change, delete, copy a meal or a day.
2. Daily totals match a reference calculation done independently of our code.
3. Without the consent for health data nothing can be added.
4. Nobody but the owner sees an entry, in the API and in the tables.
5. The local date is stored: a change of zone moves no entry.

## Step 3.6: targets and recipes

Acceptance criteria:
1. A target is set by hand or proposed from body data (Mifflin-St Jeor) and a macro
   split; a day is compared with the target that held on it.
2. A recipe computes nutrients per portion, scales, can be shared inside the
   tenant, and can be logged.

## Step 3.7: query service

Acceptance criteria:
1. A person sees their days of a range with totals, target and averages.
2. Events out of order or twice leave the newest state; nobody sees another's days.

## Step 3.8: web app

Acceptance criteria:
1. Diary of a day with totals against the target, food search, barcode by camera or
   by hand, own foods, quick entry, recipes, targets, trends.
2. Attribution of the sources is visible. English and Spanish, no axe violations,
   keyboard usable, phone first.

## Step 3.9: exit gate

Acceptance criteria:
1. On k3d: a person consents, finds a food, logs it, and sees it in the trends.
2. In CI, a real load brings several hundred thousand foods; k6 measures search
   under load within p95 200 ms and an error rate under 0.5%.
