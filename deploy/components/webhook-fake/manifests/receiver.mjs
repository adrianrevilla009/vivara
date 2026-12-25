// A tool of a tenant that hears webhooks. See README.md.
import { createServer } from "node:http";

const MOST = 1000;
const LONGEST = 100_000;
const messages = [];

const read = async (request) => {
  let body = "";
  for await (const part of request.setEncoding("utf8")) {
    body += part;
    if (body.length > LONGEST) throw new Error("Too long");
  }
  return body;
};

const answer = async (request, response) => {
  const path = request.url ?? "/";
  if (path === "/health") return response.end("ok");
  if (request.method === "GET" && path.startsWith("/_test/")) {
    const name = path.slice("/_test/".length);
    response.setHeader("content-type", "application/json");
    return response.end(JSON.stringify(messages.filter((it) => it.name === name)));
  }
  if (request.method !== "POST") {
    response.statusCode = 404;
    return response.end();
  }
  const name = path.slice(1);
  const isFirst = messages.every((it) => it.name !== name);
  const { "webhook-id": id, "webhook-timestamp": at, "webhook-signature": signature } = request.headers;
  messages.push({ name, id, at, signature, body: await read(request) });
  messages.splice(0, messages.length - MOST);
  response.statusCode = isFirst && name.startsWith("shaky") ? 500 : 200;
  return response.end();
};

createServer((request, response) => {
  answer(request, response).catch(() => {
    response.statusCode = 400;
    response.end();
  });
}).listen(8080);
