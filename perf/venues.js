// Load test for the venue API: browsing, editing, and many edits from the same version at
// once. Run against a started service: k6 run perf/venues.js (BASE defaults to :8080).
//
// The contention scenario is the point: optimistic locking must hold under load. Each
// iteration reads one venue's ETag and sends ten edits with it in parallel. Exactly one may
// win (200); the rest must be 412. A 500, or two winners, is the lost-update bug.
import http from "k6/http";
import { check } from "k6";
import { Counter } from "k6/metrics";

const BASE = __ENV.BASE || "http://localhost:8080";
const JSON_HEADERS = { "Content-Type": "application/json" };
// 412 is a correct answer to a stale edit, not a failure.
http.setResponseCallback(http.expectedStatuses(200, 201, 412));

const winners = new Counter("contention_winners");

export const options = {
  scenarios: {
    browse: { executor: "constant-arrival-rate", rate: 60, timeUnit: "1s", duration: "40s", preAllocatedVUs: 20, exec: "browse" },
    edit: { executor: "constant-arrival-rate", rate: 10, timeUnit: "1s", duration: "40s", preAllocatedVUs: 10, exec: "edit" },
    contention: { executor: "constant-vus", vus: 4, duration: "40s", exec: "contend" },
  },
  thresholds: {
    "http_req_duration{scenario:browse}": ["p(95)<150"],
    "http_req_duration{scenario:edit}": ["p(95)<300"],
    "http_req_duration{scenario:contention}": ["p(95)<500"],
    http_req_failed: ["rate<0.01"],
    checks: ["rate==1"],
  },
};

export function setup() {
  // Made here, once: init code runs in every VU, so a name made there differs per VU.
  const city = `Load-${Date.now()}`;
  const ids = [];
  for (let i = 0; i < 20; i++) {
    const r = http.post(`${BASE}/venues`, JSON.stringify({ name: `Hall ${i}`, city, capacity: 500 }), { headers: JSON_HEADERS });
    check(r, { "setup venue created": (res) => res.status === 201 });
    ids.push(r.json("id"));
  }
  return { ids, city };
}

const pick = (ids) => ids[Math.floor(Math.random() * ids.length)];

export function browse({ ids, city }) {
  const one = http.get(`${BASE}/venues/${pick(ids)}`, { tags: { name: "GET /venues/{id}" } });
  check(one, { "venue read": (r) => r.status === 200 && r.headers.Etag !== undefined });
  const listed = http.get(`${BASE}/venues?city=${encodeURIComponent(city)}`, { tags: { name: "GET /venues?city" } });
  check(listed, { "city lists all 20": (r) => r.status === 200 && r.json().length === 20 });
}

export function edit({ ids }) {
  const id = pick(ids.slice(0, 15)); // venues 15-19 are reserved for contention
  const read = http.get(`${BASE}/venues/${id}`, { tags: { name: "GET /venues/{id}" } });
  const put = http.put(
    `${BASE}/venues/${id}/capacity`,
    JSON.stringify({ capacity: 100 + Math.floor(Math.random() * 900) }),
    { headers: { ...JSON_HEADERS, "If-Match": read.headers.Etag }, tags: { name: "PUT /venues/{id}/capacity" } },
  );
  // Another edit may land between the read and the write: 412 is the right answer then.
  check(put, { "edit applied or refused as stale": (r) => r.status === 200 || r.status === 412 });
}

export function contend({ ids }) {
  const id = ids[15 + (__VU % 5)];
  const etag = http.get(`${BASE}/venues/${id}`, { tags: { name: "GET /venues/{id}" } }).headers.Etag;
  const edits = [];
  for (let i = 0; i < 10; i++) {
    edits.push({
      method: "PUT",
      url: `${BASE}/venues/${id}/capacity`,
      body: JSON.stringify({ capacity: 1000 + i }),
      params: { headers: { ...JSON_HEADERS, "If-Match": etag }, tags: { name: "PUT /venues/{id}/capacity (same version x10)" } },
    });
  }
  const results = http.batch(edits);
  const won = results.filter((r) => r.status === 200).length;
  winners.add(won);
  check(results, {
    "only 200 or 412, never 500": (rs) => rs.every((r) => r.status === 200 || r.status === 412),
    "at most one edit wins": () => won <= 1,
  });
}
