// A stand-in for the parts of the Stripe API that Vivara uses, for tests and local clusters
// without a key. It keeps everything in memory, moves no money and is never used in production.
// Documentation: deploy/components/stripe-fake/README.md.
import { createHmac, randomBytes } from "node:crypto";
import { createServer } from "node:http";

const {
  PORT = "8080",
  // Where browsers find the pages of this server.
  PUBLIC_URL = `http://localhost:${PORT}`,
  WEBHOOK_URL,
  PLATFORM_SECRET = "whsec_platform",
  ACCOUNTS_SECRET = "whsec_accounts",
} = process.env;

const DAY = 86_400;
const objects = new Map();
const answers = new Map();
const events = [];
/** How often each message was taken in. */
const taken = new Map();

const now = () => Math.floor(Date.now() / 1000);
const id = (prefix) => `${prefix}_${randomBytes(12).toString("hex")}`;

/** Objects belong to the account they were made on; "" is the platform. */
const keep = (account, object) => {
  objects.set(object.id, { account, object });
  return object;
};

class Refusal extends Error {
  constructor(status, code, message) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

const find = (account, wanted) => {
  const known = objects.get(wanted);
  if (!known || known.account !== account) {
    throw new Refusal(404, "resource_missing", `No such object: '${wanted}'`);
  }
  return known.object;
};

/** Reads `a[b][0][c]=d`, as the libraries of Stripe write it. */
const parse = (text) => {
  const root = Object.create(null);
  for (const [name, value] of new URLSearchParams(text)) {
    const path = name.split(/[[\]]+/).filter(Boolean);
    const last = path.pop();
    let at = root;
    for (const step of path) at = at[step] ??= Object.create(null);
    at[last] = value;
  }
  return root;
};

const list = (data, more = false) => ({ object: "list", data, has_more: more, url: "/v1" });

// Webhooks: signed and repeated like the real ones, in the order in which things happened.

let sending = Promise.resolve();
let isSilent = false;

const sign = (payload, secret) => {
  const at = now();
  return `t=${at},v1=${createHmac("sha256", secret).update(`${at}.${payload}`).digest("hex")}`;
};

const deliver = async (event) => {
  if (!WEBHOOK_URL) return;
  const payload = JSON.stringify(event);
  const secret = event.account ? ACCOUNTS_SECRET : PLATFORM_SECRET;
  for (let attempt = 0; attempt < 30; attempt++) {
    try {
      const answer = await fetch(WEBHOOK_URL, {
        method: "POST",
        headers: { "Content-Type": "application/json", "Stripe-Signature": sign(payload, secret) },
        body: payload,
        signal: AbortSignal.timeout(10_000),
      });
      await answer.arrayBuffer();
      if (answer.ok) {
        taken.set(event.id, (taken.get(event.id) ?? 0) + 1);
        return;
      }
      console.log(`${event.type} ${event.id}: ${answer.status}`);
    } catch (failure) {
      console.log(`${event.type} ${event.id}: ${failure.message}`);
    }
    await new Promise((done) => setTimeout(done, Math.min(250 * 2 ** attempt, 10_000)));
  }
};

const send = (event) => {
  sending = sending.then(() => deliver(event));
};

const tell = (type, account, object) => {
  if (isSilent) return;
  const event = {
    id: id("evt"),
    object: "event",
    type,
    created: now(),
    livemode: false,
    data: { object: structuredClone(object) },
    ...(account && { account }),
  };
  events.push(event);
  send(event);
};

// What Stripe does when somebody pays.

let invoices = 0;

const invoice = (account, { cents, name, metadata = {}, subscription, end, paid = true }) => {
  const at = now();
  const made = id("in");
  return keep(account, {
    id: made,
    object: "invoice",
    number: `TEST-${String(++invoices).padStart(4, "0")}`,
    created: at,
    currency: "eur",
    status: paid ? "paid" : "open",
    amount_due: cents,
    amount_paid: paid ? cents : 0,
    total: cents,
    metadata,
    hosted_invoice_url: `${PUBLIC_URL}/invoice/${made}`,
    invoice_pdf: `${PUBLIC_URL}/invoice/${made}?pdf`,
    lines: list([{ id: id("il"), object: "line_item", description: name, amount: cents, period: { start: at, end: end ?? at } }]),
    parent: subscription
      ? { type: "subscription_details", subscription_details: { subscription, metadata: {} } }
      : null,
  });
};

const pay = (account, session) => {
  const { cents, name } = session._sold;
  if (session.mode === "payment") {
    const payment = id("pi");
    const charge = keep(account, {
      id: id("ch"),
      object: "charge",
      amount: cents,
      amount_refunded: 0,
      refunded: false,
      payment_intent: payment,
      application_fee_amount: session._sold.fee,
    });
    keep(account, { id: payment, object: "payment_intent", latest_charge: charge.id, metadata: session._sold.paymentMetadata });
    const paid = invoice(account, { cents, name, metadata: session._sold.metadata });
    Object.assign(session, { payment_intent: payment, invoice: paid.id });
    tell("invoice.paid", account, paid);
  } else {
    const trial = session._sold.trial;
    const start = now();
    const end = start + (trial || 30) * DAY;
    const subscription = keep(account, {
      id: id("sub"),
      object: "subscription",
      status: trial ? "trialing" : "active",
      cancel_at_period_end: false,
      cancel_at: null,
      created: start,
      metadata: session._sold.metadata,
      items: list([
        {
          id: id("si"),
          object: "subscription_item",
          current_period_start: start,
          current_period_end: end,
          price: { id: id("price"), object: "price", unit_amount: cents, nickname: name },
        },
      ]),
    });
    const first = invoice(account, { cents: trial ? 0 : cents, name, subscription: subscription.id, end });
    Object.assign(session, { subscription: subscription.id, invoice: first.id });
    tell("customer.subscription.created", account, subscription);
    tell("invoice.paid", account, first);
  }
  Object.assign(session, { status: "complete", payment_status: "paid" });
  tell("checkout.session.completed", account, session);
};

const renew = (account, subscription, succeeds) => {
  const item = subscription.items.data[0];
  const start = item.current_period_end;
  const end = start + 30 * DAY;
  if (subscription.cancel_at_period_end) {
    subscription.status = "canceled";
    tell("customer.subscription.deleted", account, subscription);
    return;
  }
  Object.assign(item, { current_period_start: start, current_period_end: end });
  subscription.status = succeeds ? "active" : "past_due";
  const cents = item.price.unit_amount;
  const next = invoice(account, { cents, name: item.price.nickname, subscription: subscription.id, end, paid: succeeds });
  tell(succeeds ? "invoice.paid" : "invoice.payment_failed", account, next);
  tell("customer.subscription.updated", account, subscription);
};

// The API.

const api = {
  "POST /v1/accounts": (_, body) =>
    keep("", { id: id("acct"), object: "account", charges_enabled: false, controller: body.controller, metadata: body.metadata ?? {} }),
  "GET /v1/accounts/:id": (_, __, wanted) => find("", wanted),
  "POST /v1/account_links": (_, body) => {
    find("", body.account);
    const link = keep("", { id: id("link"), object: "account_link", _account: body.account, _back: body.return_url });
    return { object: "account_link", created: now(), expires_at: now() + 300, url: `${PUBLIC_URL}/onboard/${link.id}` };
  },
  "POST /v1/checkout/sessions": (account, body) => {
    if (account && !find("", account).charges_enabled) {
      throw new Refusal(400, "account_invalid", "The account cannot take payments yet");
    }
    const { price_data: price } = body.line_items[0];
    const monthly = body.mode === "subscription";
    if (monthly !== Boolean(price.recurring)) throw new Refusal(400, "parameter_invalid", "Price and mode differ");
    const details = monthly ? body.subscription_data : body.invoice_creation?.invoice_data;
    const session = {
      id: id("cs_test"),
      object: "checkout.session",
      mode: body.mode,
      status: "open",
      payment_status: "unpaid",
      payment_intent: null,
      metadata: body.metadata ?? {},
      success_url: body.success_url,
      cancel_url: body.cancel_url,
      _sold: {
        name: price.product_data.name,
        cents: Number(price.unit_amount),
        metadata: details?.metadata ?? {},
        paymentMetadata: body.payment_intent_data?.metadata ?? {},
        trial: Number(details?.trial_period_days ?? 0),
        fee: Number(body.payment_intent_data?.application_fee_amount ?? 0),
      },
    };
    session.url = `${PUBLIC_URL}/pay/${session.id}`;
    return keep(account, session);
  },
  "GET /v1/checkout/sessions/:id": find3,
  "GET /v1/subscriptions/:id": find3,
  "POST /v1/subscriptions/:id": (account, body, wanted) => {
    const subscription = find(account, wanted);
    if (subscription.status === "canceled") throw new Refusal(404, "resource_missing", "The subscription is over");
    if (body.cancel_at_period_end !== undefined) subscription.cancel_at_period_end = body.cancel_at_period_end === "true";
    const change = body.items?.[0];
    if (change) subscription.items.data[0].price = find(account, change.price);
    Object.assign(subscription.metadata, body.metadata);
    tell("customer.subscription.updated", account, subscription);
    return subscription;
  },
  "DELETE /v1/subscriptions/:id": (account, _, wanted) => {
    const subscription = find(account, wanted);
    subscription.status = "canceled";
    tell("customer.subscription.deleted", account, subscription);
    return subscription;
  },
  "GET /v1/payment_intents/:id": find3,
  "GET /v1/invoices/:id": find3,
  "GET /v1/invoices": (account, query) => {
    const all = [...objects.values()]
      .filter((it) => it.account === account && it.object.object === "invoice")
      .map((it) => it.object)
      .filter((it) => !query.status || it.status === query.status)
      .filter((it) => it.created >= Number(query.created?.gte ?? 0) && it.created < Number(query.created?.lt ?? Infinity))
      .reverse();
    const from = query.starting_after ? all.findIndex((it) => it.id === query.starting_after) + 1 : 0;
    const limit = Number(query.limit ?? 10);
    return list(all.slice(from, from + limit), all.length > from + limit);
  },
  "GET /v1/charges/:id": find3,
  "POST /v1/refunds": (account, body) => {
    const charge = find(account, find(account, body.payment_intent).latest_charge);
    if (charge.refunded) throw new Refusal(400, "charge_already_refunded", "The charge was refunded before");
    Object.assign(charge, { refunded: true, amount_refunded: charge.amount });
    tell("charge.refunded", account, charge);
    return { id: id("re"), object: "refund", amount: charge.amount, charge: charge.id, status: "succeeded" };
  },
  "POST /v1/prices": (account, body) =>
    keep(account, {
      id: id("price"),
      object: "price",
      unit_amount: Number(body.unit_amount),
      nickname: body.product_data.name,
      recurring: body.recurring,
    }),
};

function find3(account, _, wanted) {
  return find(account, wanted);
}

const route = (method, path) => {
  const exact = api[`${method} ${path}`];
  if (exact) return { handle: exact };
  const cut = path.lastIndexOf("/");
  const handle = api[`${method} ${path.slice(0, cut)}/:id`];
  return handle && { handle, wanted: decodeURIComponent(path.slice(cut + 1)) };
};

const answerApi = (request, url, body) => {
  if (!/^Bearer (sk|rk)_test_/.test(request.headers.authorization ?? "")) {
    throw new Refusal(401, null, "Invalid API key");
  }
  const found = route(request.method, url.pathname);
  if (!found) throw new Refusal(404, null, `Unrecognized request URL (${request.method}: ${url.pathname})`);
  const account = request.headers["stripe-account"] ?? "";
  const key = request.headers["idempotency-key"];
  const seen = key && answers.get(`${account} ${key}`);
  if (seen) {
    if (seen.body !== body) throw new Refusal(400, "idempotency_error", "The key was used with other parameters");
    return seen.answer;
  }
  const answer = found.handle(account, parse(request.method === "GET" ? url.search : body), found.wanted);
  if (key && request.method === "POST") answers.set(`${account} ${key}`, { body, answer });
  return answer;
};

// What tests do that nobody can do at Stripe.

const control = {
  /** A month passes. With `?fails` the card is refused. */
  renew: ({ account, object }, query) => renew(account, object, !query.has("fails")),
  /** Stripe gives up. */
  end: ({ account, object }) => {
    object.status = "canceled";
    tell("customer.subscription.deleted", account, object);
  },
  /** Somebody pays back at the provider's own pages. */
  refund: ({ account, object }) => api["POST /v1/refunds"](account, { payment_intent: object.id }),
  /** Every message once more, newest first. */
  replay: () => [...events].reverse().forEach(send),
  /** Somebody pays whose message never arrives. */
  "pay-silently": ({ account, object }) => {
    isSilent = true;
    pay(account, object);
    isSilent = false;
  },
};

// The pages. Nothing on them comes from a browser unescaped.

const escape = (text) => String(text).replace(/[&<>"']/g, (it) => `&#${it.charCodeAt(0)};`);

const page = (title, body) => `<!doctype html>
<html lang="en">
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width" />
<title>${escape(title)}</title>
<style>
  body { font: 1rem/1.5 system-ui, sans-serif; max-width: 26rem; margin: 3rem auto; padding: 0 1rem; color: #1a1a1a; }
  .note { background: #fff4ce; padding: 0.5rem 0.75rem; }
  button { font: inherit; padding: 0.6rem 1.2rem; margin: 0 0.5rem 0.5rem 0; }
</style>
<main>
<p class="note">Test mode. This page stands in for Stripe; no money moves.</p>
<h1>${escape(title)}</h1>
${body}
</main>
</html>`;

const euros = (cents) => `€${(cents / 100).toFixed(2)}`;

const pages = {
  pay: (method, { account, object: session }) => {
    if (session.object !== "checkout.session") throw new Refusal(404, null, "No such page");
    if (session.status !== "open") return { to: session.success_url };
    if (method === "POST") {
      pay(account, session);
      return { to: session.success_url };
    }
    const { name, cents, trial } = session._sold;
    const when = session.mode === "payment" ? "once" : trial ? `every month after ${trial} days` : "every month";
    return {
      html: page(
        "Pay",
        `<p>${escape(name)}: <strong>${euros(cents)}</strong> ${when}</p>
<form method="post"><button>Pay</button></form>
<p><a href="${escape(session.cancel_url)}">Back without paying</a></p>`,
      ),
    };
  },
  onboard: (method, { object: link }) => {
    if (link.object !== "account_link") throw new Refusal(404, null, "No such page");
    if (method === "POST") {
      const account = find("", link._account);
      account.charges_enabled = true;
      tell("account.updated", account.id, account);
      return { to: link._back };
    }
    return {
      html: page(
        "About your business",
        `<p>Stripe asks here who you are and where your money goes.</p>
<form method="post"><button>Complete</button></form>`,
      ),
    };
  },
  invoice: (_, { object: made }) => {
    if (made.object !== "invoice") throw new Refusal(404, null, "No such page");
    const [line] = made.lines.data;
    return {
      html: page(`Invoice ${made.number}`, `<p>${escape(line.description)}: ${euros(made.total)} (${escape(made.status)})</p>`),
    };
  },
};

const respond = (response, status, type, body, headers = {}) =>
  response.writeHead(status, { "Content-Type": type, "Request-Id": id("req"), ...headers }).end(body);

const handle = async (request, response) => {
  const url = new URL(request.url, "http://localhost");
  let body = "";
  for await (const chunk of request) body += chunk;
  const [, first, second, third] = url.pathname.split("/");
  try {
    if (first === "health") return respond(response, 200, "text/plain", "ok");
    if (first === "_test") {
      if (second === "events") return respond(response, 200, "application/json", JSON.stringify(events));
      if (second === "taken") {
        // How often each of them was answered with a success.
        const counts = events.map((it) => taken.get(it.id) ?? 0);
        return respond(response, 200, "application/json", JSON.stringify(counts));
      }
      const action = Object.hasOwn(control, second) && control[second];
      if (!action || request.method !== "POST") throw new Refusal(404, null, "No such control");
      if (third && !objects.has(third)) throw new Refusal(404, null, "No such object");
      action(third && objects.get(third), url.searchParams);
      return respond(response, 200, "application/json", "{}");
    }
    if (Object.hasOwn(pages, first)) {
      const known = objects.get(second);
      if (!known) throw new Refusal(404, null, "No such page");
      const { to, html } = pages[first](request.method, known);
      return to
        ? respond(response, 303, "text/plain", "", { Location: to })
        : respond(response, 200, "text/html; charset=utf-8", html);
    }
    return respond(response, 200, "application/json", JSON.stringify(answerApi(request, url, body)));
  } catch (failure) {
    if (!(failure instanceof Refusal)) console.error(failure);
    const { status = 500, code = null, message } = failure;
    const type = status === 401 ? "authentication_error" : "invalid_request_error";
    return respond(response, status, "application/json", JSON.stringify({ error: { type, code, message } }));
  }
};

createServer(handle).listen(Number(PORT), () => console.log(`Listening on ${PORT}`));
process.on("SIGTERM", () => process.exit(0));
