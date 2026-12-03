const AUTOGOPAY_BASE_URL = "https://api-pg.autogopay.site";

const CORS_HEADERS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, Authorization, X-Device-Id",
  "Access-Control-Max-Age": "86400",
};

function jsonResponse(body, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      ...CORS_HEADERS,
      ...extraHeaders,
    },
  });
}

export default {
  async fetch(request, env) {
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS_HEADERS });
    }

    if (!env.QRIS_API_KEY) {
      return jsonResponse({ error: "Server misconfigured: QRIS_API_KEY missing" }, 500);
    }
    if (!env.DONATIONS_KV) {
      return jsonResponse({ error: "Server misconfigured: DONATIONS_KV binding missing" }, 500);
    }

    const url = new URL(request.url);
    const pathname = url.pathname.replace(/\/+$/, "") || "/";

    try {
      // 1. POST /donation/qris
      if (request.method === "POST" && pathname === "/donation/qris") {
        let body;
        try {
          body = await request.json();
        } catch {
          return jsonResponse({ error: "Invalid JSON body" }, 400);
        }

        const deviceId = typeof body?.device_id === "string" ? body.device_id.trim() : "";
        const donorName = typeof body?.donor_name === "string" ? body.donor_name.trim() : "";
        const amount = Number(body?.amount);

        if (!deviceId) {
          return jsonResponse({ error: "device_id wajib diisi" }, 400);
        }
        if (!Number.isInteger(amount) || amount < 1000 || amount > 1000000) {
          return jsonResponse({ error: "amount harus bilangan bulat antara 1000 sampai 1000000" }, 400);
        }

        const cleanPrefix = deviceId.replace(/[^a-zA-Z0-9]/g, "").slice(0, 8).toUpperCase() || "DEVICE";
        const merchantRef = `DONASI-${cleanPrefix}-${Date.now()}`;

        const gatewayRes = await fetch(`${AUTOGOPAY_BASE_URL}/qris`, {
          method: "POST",
          headers: {
            "Content-Type": "application/json",
            "X-API-Key": env.QRIS_API_KEY,
          },
          body: JSON.stringify({
            amount,
            merchant_ref: merchantRef,
          }),
        });

        const gatewayRaw = await gatewayRes.text();
        let gatewayJson = {};
        try {
          gatewayJson = gatewayRaw ? JSON.parse(gatewayRaw) : {};
        } catch {
          gatewayJson = { message: gatewayRaw };
        }

        if (gatewayRes.status === 429) {
          const retryAfter = gatewayRes.headers.get("Retry-After");
          const extra = retryAfter ? { "Retry-After": retryAfter } : {};
          return jsonResponse(
            {
              error: gatewayJson?.error || gatewayJson?.message || "Terlalu banyak permintaan, coba lagi sebentar.",
              retry_after: retryAfter ? Number(retryAfter) || retryAfter : undefined,
            },
            429,
            extra
          );
        }

        if (!gatewayRes.ok) {
          return jsonResponse(
            {
              error: gatewayJson?.error || gatewayJson?.message || `Gateway error (${gatewayRes.status})`,
            },
            gatewayRes.status
          );
        }

        const data = gatewayJson?.data ?? gatewayJson;
        const txId = String(data?.id ?? "");
        if (!txId) {
          return jsonResponse({ error: "Response gateway tidak menyertakan id transaksi" }, 502);
        }

        await env.DONATIONS_KV.put(
          `tx:${txId}`,
          JSON.stringify({
            device_id: deviceId,
            amount,
            donor_name: donorName,
            merchant_ref: merchantRef,
            created_at: new Date().toISOString(),
          }),
          { expirationTtl: 86400 }
        );

        return jsonResponse({
          id: txId,
          amount: Number(data?.amount ?? amount),
          status: data?.status ?? "pending",
          qr_string: data?.qr_string ?? data?.qris_string ?? "",
          qr_url: data?.qr_url ?? "",
          expires_at_iso: data?.expires_at_iso ?? data?.expires_at ?? "",
        });
      }

      // 2. GET /donation/qris/:id
      const qrisMatch = pathname.match(/^\/donation\/qris\/([^/]+)$/);
      if (request.method === "GET" && qrisMatch) {
        const txId = decodeURIComponent(qrisMatch[1]);

        const gatewayRes = await fetch(`${AUTOGOPAY_BASE_URL}/qris/${encodeURIComponent(txId)}`, {
          method: "GET",
          headers: {
            "X-API-Key": env.QRIS_API_KEY,
          },
        });

        const gatewayRaw = await gatewayRes.text();
        let gatewayJson = {};
        try {
          gatewayJson = gatewayRaw ? JSON.parse(gatewayRaw) : {};
        } catch {
          gatewayJson = { message: gatewayRaw };
        }

        if (gatewayRes.status === 429) {
          const retryAfter = gatewayRes.headers.get("Retry-After");
          const extra = retryAfter ? { "Retry-After": retryAfter } : {};
          return jsonResponse(
            {
              error: gatewayJson?.error || gatewayJson?.message || "Rate limit tercapai",
            },
            429,
            extra
          );
        }

        if (!gatewayRes.ok) {
          return jsonResponse(
            {
              error: gatewayJson?.error || gatewayJson?.message || `Gateway error (${gatewayRes.status})`,
            },
            gatewayRes.status
          );
        }

        const data = gatewayJson?.data ?? gatewayJson;
        const status = data?.status ?? "pending";
        const paidAt = data?.paid_at ?? null;

        if (status === "paid") {
          const txRaw = await env.DONATIONS_KV.get(`tx:${txId}`);
          if (txRaw) {
            try {
              const txInfo = JSON.parse(txRaw);
              if (txInfo?.device_id) {
                await env.DONATIONS_KV.put(
                  `donor:${txInfo.device_id}`,
                  JSON.stringify({
                    paid: true,
                    tx_id: txId,
                    amount: Number(data?.amount ?? txInfo.amount ?? 0),
                    donor_name: txInfo.donor_name || "",
                    paid_at: paidAt || new Date().toISOString(),
                  })
                );
              }
            } catch {
              // Abaikan jika JSON rusak
            }
          }
        }

        return jsonResponse({
          id: txId,
          status,
          paid_at: paidAt,
        });
      }

      // 3. GET /donation/status/:device_id
      const statusMatch = pathname.match(/^\/donation\/status\/([^/]+)$/);
      if (request.method === "GET" && statusMatch) {
        const deviceId = decodeURIComponent(statusMatch[1]).trim();
        if (!deviceId) {
          return jsonResponse({ has_donated: false }, 400);
        }

        const donorRecord = await env.DONATIONS_KV.get(`donor:${deviceId}`);
        return jsonResponse({
          has_donated: donorRecord !== null,
        });
      }

      return jsonResponse({ error: "Endpoint tidak ditemukan" }, 404);
    } catch (err) {
      return jsonResponse(
        { error: err instanceof Error ? err.message : "Internal Worker Error" },
        500
      );
    }
  },
};