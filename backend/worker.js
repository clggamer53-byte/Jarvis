// JARVIS AI proxy for Cloudflare Workers.
// It keeps your Claude API key off the phone. The app only knows APP_TOKEN.
//
// Secrets to add in Cloudflare (Settings > Variables and secrets):
//   ANTHROPIC_API_KEY  your key from console.anthropic.com
//   APP_TOKEN          a long random password you choose; the app sends it
// Optional: DAILY_LIMIT (text, default 300 requests a day) and a KV namespace bound as USAGE.

const MODELS = ["claude-haiku-5-5", "claude-sonnet-5-5"];

export default {
  async fetch(request, env) {
    if (request.method !== "POST") return new Response("JARVIS proxy is running.");
    if (request.headers.get("Authorization") !== `Bearer ${env.APP_TOKEN}`) {
      return new Response("Unauthorized", { status: 401 });
    }

    let body;
    try {
      body = await request.json();
    } catch {
      return new Response("Bad request", { status: 400 });
    }
    if (!MODELS.includes(body.model)) return new Response("Model not allowed", { status: 400 });

    // Optional daily limit, so a leaked token cannot run up a big bill.
    if (env.USAGE) {
      const day = new Date().toISOString().slice(0, 10);
      const used = parseInt((await env.USAGE.get(day)) || "0", 10);
      if (used >= parseInt(env.DAILY_LIMIT || "300", 10)) {
        return new Response("Daily limit reached", { status: 429 });
      }
      await env.USAGE.put(day, String(used + 1), { expirationTtl: 172800 });
    }

    // Pass on only what the app needs, with a cap on the reply size.
    const clean = {
      model: body.model,
      max_tokens: Math.min(body.max_tokens || 600, 800),
      system: body.system,
      tools: body.tools,
      messages: body.messages,
    };

    const reply = await fetch("https://api.anthropic.com/v1/messages", {
      method: "POST",
      headers: {
        "content-type": "application/json",
        "x-api-key": env.ANTHROPIC_API_KEY,
        "anthropic-version": "2023-06-01",
      },
      body: JSON.stringify(clean),
    });
    return new Response(reply.body, {
      status: reply.status,
      headers: { "content-type": "application/json" },
    });
  },
};
