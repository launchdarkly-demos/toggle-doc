async function request(method, path, body) {
  const res = await fetch(`/api${path}`, {
    method,
    headers: body ? { "Content-Type": "application/json" } : undefined,
    body: body ? JSON.stringify(body) : undefined,
  });
  const data = await res.json().catch(() => ({}));
  return { ok: res.ok, status: res.status, data };
}

const q = (persona) => `persona=${encodeURIComponent(persona)}`;

export const api = {
  config: () => request("GET", "/config"),
  state: (persona) => request("GET", `/state?${q(persona)}`),
  submitClaim: (persona) => request("POST", `/claims?${q(persona)}`),
  pharmacy: (persona) => request("GET", `/pharmacy?${q(persona)}`),
  ask: (persona, question) => request("POST", `/assistant?${q(persona)}`, { question }),
  feedback: (persona, helpful) => request("POST", `/assistant/feedback?${q(persona)}`, { helpful }),
  book: (persona, slot, video) => request("POST", `/appointments?${q(persona)}`, { slot, video: String(video) }),
  priorAuth: (persona, service) => request("POST", `/prior-auth?${q(persona)}`, { service }),
  demo: () => request("GET", "/demo"),
  setDemo: (changes) => request("POST", "/demo", changes),
};
