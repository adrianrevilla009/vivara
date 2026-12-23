# model-fake

Stands in for a model on clusters without one, and in the end-to-end tests. It answers
`POST /api/chat` as [Ollama](https://docs.ollama.com/api/chat) does, at once and always the same:

- **A photo** shows 250 g of lentils and 40 g of bread, whatever is on it.
- **A sentence** is taken apart at commas and at "and" or "y": `200 g rice` is 200 g of rice, `no bread` takes the
  bread out of the list from before, and anything else is 100 g of what it says.

So it proves the way of a photo through the services and nothing about how well a model recognises food; the
evaluation does that (`docs/evaluation/`). `docs/runbooks/food-model.md` says how to use a real model instead.
