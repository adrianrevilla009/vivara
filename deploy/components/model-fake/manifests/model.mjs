// A stand-in for an Ollama server with a model that recognises food, for tests and local clusters.
// Documentation: deploy/components/model-fake/README.md.
import { createServer } from "node:http";

const { PORT = "8080" } = process.env;
const LARGEST = 4 * 1024 * 1024;

const PLATE = {
  English: [
    { name: "Lentils", grams: 250, confidence: 82 },
    { name: "Bread", grams: 40, confidence: 45 },
  ],
  Spanish: [
    { name: "Lentejas", grams: 250, confidence: 82 },
    { name: "Pan", grams: 40, confidence: 45 },
  ],
};

const same = (a, b) => a.toLowerCase() === b.toLowerCase();

/** Every part of the sentence adds a food, changes its weight or takes it away. */
const understand = ({ before = [], words }) => {
  let foods = before;
  for (const part of words.split(/,| and | y /i).map((text) => text.trim()).filter(Boolean)) {
    const [, gone] = /^(?:no|sin) (.+)$/i.exec(part) ?? [];
    const [, grams = "100", food = part] = /^(\d{1,4}) ?g(?: of| de)? (.+)$/i.exec(part) ?? [];
    const name = gone ?? food;
    foods = foods.filter((known) => !same(known.name, name));
    if (!gone) foods = [...foods, { name, grams: Number(grams), confidence: 70 }];
  }
  return foods;
};

const answer = ({ messages: [system, person] }) => {
  const language = system.content.includes("Spanish") ? "Spanish" : "English";
  return person.images ? PLATE[language] : understand(JSON.parse(person.content));
};

const read = async (request) => {
  const parts = [];
  let size = 0;
  for await (const part of request) {
    size += part.length;
    if (size > LARGEST) throw new Error("too large");
    parts.push(part);
  }
  return JSON.parse(Buffer.concat(parts).toString());
};

const server = createServer(async (request, response) => {
  const send = (status, body) => {
    response.writeHead(status, { "Content-Type": "application/json" }).end(JSON.stringify(body));
  };
  if (request.url === "/health") return send(200, {});
  if (request.method !== "POST" || request.url !== "/api/chat") return send(404, { error: "not found" });
  try {
    const question = await read(request);
    const content = JSON.stringify({ foods: answer(question) });
    return send(200, {
      model: question.model,
      message: { role: "assistant", content },
      done: true,
      done_reason: "stop",
      prompt_eval_count: 0,
      eval_count: 0,
    });
  } catch (failure) {
    return send(400, { error: failure.message });
  }
});

server.listen(Number(PORT));
process.on("SIGTERM", () => server.close(() => process.exit(0)));
