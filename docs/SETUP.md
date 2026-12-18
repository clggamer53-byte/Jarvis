# Connecting Claude to JARVIS

JARVIS never holds your Claude API key. A tiny proxy on Cloudflare holds it, and the app only knows a separate access token.

1. **Anthropic API account.** Sign up at https://console.anthropic.com, add a small credit (this is separate from a claude.ai plan) and create an API key. Keep it private.
2. **Cloudflare account.** Sign up free at https://dash.cloudflare.com/sign-up.
3. In Cloudflare open **Workers & Pages**, then **Create**, **Start with Hello World**, name it `jarvis-proxy`, **Deploy**, then **Edit code**.
4. Delete the sample code, paste all of `backend/worker.js` from this repository, then **Deploy**.
5. Open the worker, **Settings**, **Variables and secrets**, and add two **Secrets**:
   - `ANTHROPIC_API_KEY`: your key from step 1
   - `APP_TOKEN`: a long random password you invent (20+ letters and numbers)
6. Optional spending protection: create a **KV namespace** named `usage`, bind it to the worker as `USAGE`, and add a text variable `DAILY_LIMIT` (for example `200`). Without this there is no daily cap.
7. Copy the worker address (like `https://jarvis-proxy.yourname.workers.dev`).
8. In the JARVIS app open **Apps**, paste the address and `APP_TOKEN`, tap **Save**, then **Test connection**.

Also set a monthly spend limit in the Anthropic console.

## Free option: Google Gemini (no proxy, no card)
1. On your phone open aistudio.google.com and sign in with Google.
2. Tap **Get API key** and create a key.
3. In JARVIS open **Apps**, paste it under *Google Gemini (free)*, tap **Save key**, then **Test connection**.
The key stays encrypted on your phone. Never share it or put it in GitHub. If Claude is also connected, Claude is used.
