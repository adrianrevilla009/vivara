# Prompt library

Prompts that the product sends to models. Each one is a directory with a file for each version.

| Prompt | Used by | Answers |
| --- | --- | --- |
| [`food-photo`](food-photo/) | `photo-analysis`, for a photo of a meal | Foods with grams and confidence |
| [`food-sentence`](food-sentence/) | `photo-analysis`, for a sentence, and for corrections of an answer | The same |

## Rules

- A version never changes once it was merged. A better text is a new version (`v2.md`), chosen in the configuration.
- The version is stored with every answer and is part of the key of repeated answers, so that answers can be compared.
- The shape of the answer is no part of the text: the service gives it to the model as a JSON schema.
- `{{language}}` is replaced by the language of the person. A prompt has no other gaps, and what people write goes into
  a message of its own, never into the prompt.
- A new version needs a run of the `food-evaluation` workflow, and its report in `docs/evaluation/`.
