---
description: Run the full quality gate and fix failures
---
Run `task gate`. If it fails, fix the cause (never skip, disable or weaken a
check), then re-run only the failing part until it passes, and finish with one
full `task gate`. Report what failed and what you changed.
