// A family member's sign-in link: https://<project>.supabase.co/functions/v1/join?d=...
// Chat apps only make https links tappable, so this hands the link on to the Khutru app (intent:// opens it on
// Android). Nothing is stored or logged here; d is passed through as it came. Deploy with verify_jwt off:
//   supabase functions deploy join --no-verify-jwt
const HELP = "Khutru isn't installed on this phone yet. Install it, then tap the link again.\n\n" +
  "Khutru आफ्नो फोनमा राख्नुहोस्, अनि फेरि यो लिङ्क थिच्नुहोस्।";

Deno.serve((req) => {
  const url = new URL(req.url);
  const d = url.searchParams.get("d");
  if (!d || url.searchParams.has("help")) {
    return new Response(HELP, { headers: { "content-type": "text/plain; charset=utf-8", "cache-control": "no-store" } });
  }
  // The function sees its own path without the /functions/v1 prefix the public link has.
  const help = `https://${url.host}/functions/v1/join?help=1`;
  const target = `intent://join?d=${encodeURIComponent(d)}#Intent;scheme=khutru;package=app.khutru;` +
    `S.browser_fallback_url=${encodeURIComponent(help)};end`;
  return new Response(null, { status: 302, headers: { location: target, "cache-control": "no-store", "referrer-policy": "no-referrer" } });
});
