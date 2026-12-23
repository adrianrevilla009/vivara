# How well the food model sees

The accuracy reports of the models that `photo-analysis` can use, newest first. The
[evaluation set](../../services/photo-analysis/evaluation/README.md) says what is asked, and the workflow
`food-evaluation` asks it again whenever a prompt, the model or the way of counting changes.

## 23 December 2026: `qwen3-vl:2b-instruct-q4_K_M` on a processor

**In short: it often names the food, but its weights are of no use.** For half of the photos the weight of
the meal was off by 83% or more. Whoever says "every meal weighs 198 g", the middle weight of these 40
dishes, without looking at a photo is off by 41%.

| Measure | Result |
| --- | --- |
| Prompts | `food-photo/v1`, `food-sentence/v1` |
| Photos | 40, 2 without an answer |
| Weight of the visible foods that was recognised | 75% |
| Foods named that are on the plate | 67% |
| Weight of the meal off by, median | 83% |
| The same if every meal was said to weigh 198 g | 41% |
| Seconds for a photo, median and longest | 65 and 89 |
| Tokens for a photo, in and out | 1286 and 177 |
| Price of a photo with this model | nothing but the machine |
| The same tokens at Claude Haiku 5.5 | about $0.00022 |
| The same tokens at Claude Opus 5.6 | about $0.00869 |
| Sentences | 20, 0 without an answer |
| Foods that were said and found | 89% |
| Weights within 30% | 55% |
| Sentences with exactly the right foods | 75% |
| Seconds for a sentence, median and longest | 4 and 12 |
| Tokens for a sentence, in and out | 257 and 69 |

[Run](https://github.com/adrianrevilla009/vivara/actions/runs/51340815632/job/158611309144) with every answer, on
a GitHub runner with 4 cores of an AMD EPYC 7763. The pod used all of the 5 GB it may have, which includes the
cache of the model file.

## How to read it

- **How it is counted:** a food is visible from 10 g on. A photo without an answer counts as nothing
  recognised and a weight that is off by 100%. The 198 g come from the right answers of the same dishes, so
  that guess is a little better than one made beforehand.
- **Weights:** six in ten weights that the model gives for a photo are 10 g, 100 g or 120 g, whatever is on the
  plate. Weights that somebody says in a sentence are kept; those that it has to guess there are sometimes
  close ("a can of tuna": 130 g for 120 g) and often wrong ("two boiled eggs": 2 g).
- **Names look a little better than they are.** Now and then it lists many foods, and some of them
  are right by chance: every third food that it names is not on the plate. A name also counts when only its main
  word fits ("rice" for brown rice).
- **Corrections:** three of four were understood. "That was turkey, not chicken" changed nothing.
- **The two missing answers** ended within a second or two with a broken connection. The cause is not known. The service would
  have asked again; the evaluation does not.
- **The prices are estimates** for the same number of tokens. Claude was never asked. It counts the tokens
  of a photo in its own way, and what a model thinks before it answers is paid as well.
- Forty photos from one cafeteria, taken from above, say little about a dark photo of a stew at home.

## What follows

The app asks people to check "above all the weight", and nothing is logged before they do. With this model that is
necessary, not polite. Before real users: measure a larger model on a graphics card, or let people type the
weight themselves instead of showing the guess.
