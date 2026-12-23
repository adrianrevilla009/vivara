# Evaluation set

What the food models are measured with. `tests/evaluation/food.sh` runs it, `docs/evaluation/` has the results.

- `dishes.txt`: the first 40 dishes of at least 50 g in the depth test split of
  [Nutrition5k](https://github.com/google-research-datasets/Nutrition5k) (Google Research, Creative Commons
  Attribution 4.0) from its first cafeteria. Photos from above and the weight of every ingredient. The run
  downloads both; the repository has only the numbers of the dishes.
- `sentences.json`: twenty sentences of our own in Spanish and English, four of them corrections. `names` are words of
  which one has to be in the name that the model gives.

Do not tune a prompt until it fits these dishes: the numbers would say nothing about others any more.
