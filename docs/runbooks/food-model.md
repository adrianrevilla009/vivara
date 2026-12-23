# Runbook: choose the model that recognises food (owner)

A cluster starts with `model-fake`, which always sees lentils and bread. There are three real choices.
The secret `model` says which one is used; `prepare.sh` makes it once and never replaces it.

## The open model on this cluster (free)

Needs about 5 GB of memory and, without a graphics card, up to a minute or two for a photo
([measured](../evaluation/README.md)).

```bash
task stack:up -- ollama
kubectl --context k3d-vivara -n vivara-photo-analysis delete secret model --ignore-not-found
kubectl --context k3d-vivara -n vivara-photo-analysis create secret generic model \
  --from-literal=provider=ollama --from-literal=url=http://ollama.vivara-ollama.svc:11434 \
  --from-literal=name=qwen3-vl:2b-instruct-q4_K_M \
  --from-literal=dollars-per-month=0 --from-literal=claude-api-key=
kubectl --context k3d-vivara -n vivara-photo-analysis delete pod -l app.kubernetes.io/name=photo-analysis
```

## The open model on your computer (free, faster with its graphics card)

Install [Ollama](https://ollama.com/download), let it listen for the cluster (`OLLAMA_HOST=0.0.0.0`; only in a network you
trust), and fetch the model with `ollama pull qwen3-vl:2b-instruct-q4_K_M`. Then:

```bash
kubectl --context k3d-vivara -n vivara-photo-analysis delete secret model --ignore-not-found
kubectl --context k3d-vivara -n vivara-photo-analysis create secret generic model \
  --from-literal=provider=ollama --from-literal=url=http://host.k3d.internal:11434 \
  --from-literal=name=qwen3-vl:2b-instruct-q4_K_M \
  --from-literal=dollars-per-month=0 --from-literal=claude-api-key=
kubectl --context k3d-vivara -n vivara-photo-analysis delete pod -l app.kubernetes.io/name=photo-analysis
```

A larger model, such as `qwen3-vl:8b-instruct-q4_K_M`, may see more. Measure it first: `tests/evaluation/food.sh <url> <model> <report>`.

## Claude (costs money, off)

Claude Pro or Max do not cover this; the API is paid by use. The adapter was tested against a stand-in only.
Before anybody switches it on:

1. **Decide that it may cost money**, and how much a month. `dollars-per-month` is for all centres
   together; at zero nothing is asked.
2. **Change the consent.** Photos of meals and sentences about them are data about health, and Anthropic would receive
   them. The consent for health data (version 1) does not say so, and a data processing
   agreement is needed. Claude Opus 5.6 also keeps what it gets for 30 days.
3. Make a file outside the repository and the secret from it:

   ```bash
   # ~/vivara-model.env
   provider=claude
   url=https://api.anthropic.com
   name=claude-opus-5-6
   dollars-per-month=5
   claude-api-key=...
   ```

   ```bash
   kubectl --context k3d-vivara -n vivara-photo-analysis delete secret model --ignore-not-found
   kubectl --context k3d-vivara -n vivara-photo-analysis create secret generic model \
     --from-env-file="$HOME/vivara-model.env"
   kubectl --context k3d-vivara -n vivara-photo-analysis delete pod -l app.kubernetes.io/name=photo-analysis
   ```

4. For another model set its prices too (`CLAUDE_DOLLARS_PER_MILLION_IN`, `CLAUDE_DOLLARS_PER_MILLION_OUT` in the
   rollout), or the budget counts wrong. See <https://platform.claude.com/docs/en/about-claude/pricing>.

Never commit a key. If one leaks, delete it in the console at once.
