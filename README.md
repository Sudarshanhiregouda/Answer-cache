# Answer Cache

A semantic cache for multi-turn LLM chat. It answers repeat questions from the cache instead of calling the model, keys each request on the conversation and not just the last message, and learns its own similarity threshold to stay under a target rate of wrong answers.

Built with Java 21, Spring Boot 3 and a local MiniLM embedding model (no paid API calls).

## The problem

Semantic caches save model calls by returning a stored answer when a new request is similar enough to an old one. Two gaps in current research:

- **Multi-turn chat breaks single-message keys.** "And in Go?" after "how do I sort a list in Python?" and the same words after "how do I read a file in Python?" need different answers. ContextCache ([arXiv 2506.22791](https://arxiv.org/abs/2506.22791), VLDB 2025 demo) adds conversation context to the key but gives no bound on wrong answers.
- **One global threshold is wrong for most entries.** vCache ([arXiv 2502.03771](https://arxiv.org/abs/2502.03771), ICLR 2026) learns a threshold per cached entry with a guaranteed error bound, but assumes independent requests and single-turn prompts. MVR-cache ([arXiv 2605.24914](https://arxiv.org/abs/2605.24914), ICML 2026) also leaves multi-turn evaluation out.

This project combines the two: context-aware keys, and thresholds learned online against a target wrong-answer rate, measured on multi-turn traffic.

## How it works

```
 chat backend ──POST /api/cache/lookup {context, query}──▶ key = embed(query) ⊕ embed(last 2 user turns + query)
      │                                                     nearest cached entry, similarity s
      │◀── hit: cached answer                               serve if s ≥ the entry's learned threshold
      │◀── miss: call the model, then
      └──POST /api/cache/record {context, query, answer}──▶ same answer as nearest? label (s, right/wrong)
                                                            different? store a new entry
```

- **Keys.** Three strategies: `query` (the last message only, as most caches do), `context` (the last two user turns plus the message, embedded as one text), and `blend` (the mean of both similarities, the default).
- **Learned threshold.** Every model call doubles as a label: how similar the request was to its nearest entry, and whether that entry's answer would have been right. The global threshold is the lowest similarity where the 95% upper bound on the share of requests getting a wrong answer stays under the target. It starts at "serve nothing", so early traffic is all labels.
- **Per-entry veto.** An entry whose answer was wrong for a near-identical request never serves again; one that was wrong at similarity s stops serving at or below s.
- **Exploration.** 5% of would-be hits still go to the model, so the cache keeps learning above its threshold. Those labels are weighted by 20, since each stands for the hits that were not checked.

## Results

Test stream in [`datasets/multiturn`](datasets/multiturn): 3,000 requests over 120 intents (12 programming tasks in 6 languages, 6 travel questions about 8 cities). Half are standalone questions; the rest are follow-ups that switch the language or city ("what about Go?") or the task ("and parsing JSON?"). Two requests deserve the same answer exactly when their intents match. Results are averaged over 3 request orders.

"Served" is the share of requests answered from the cache (model calls saved). "Wrong" is the share of all requests that got a wrong cached answer. The fixed threshold column picks the best of 50 thresholds **using the test stream itself**, which a real deployment cannot do; the learned column has no tuning.

| Key | Target wrong rate | Best fixed threshold (tuned on test data) | Fixed: served / wrong | Learned: served / wrong |
|---|---|---|---|---|
| query | 1% | none qualifies | - | 20.4% / 12.67% |
| query | 2% | none qualifies | - | 18.4% / 11.59% |
| query | 5% | none qualifies | - | 8.4% / 5.28% |
| query | 10% | none qualifies | - | 9.1% / 5.24% |
| context | 1% | 0.98 | 21.1% / 0.88% | 18.6% / 0.43% |
| context | 2% | 0.97 | 22.2% / 1.49% | 20.9% / 1.30% |
| context | 5% | 0.93 | 29.2% / 4.99% | 28.9% / 5.86% |
| context | 10% | 0.91 | 35.5% / 8.60% | 39.5% / 12.31% |
| blend | 1% | 0.87 | 27.5% / 0.70% | 21.2% / 0.34% |
| blend | 2% | 0.85 | 34.7% / 1.66% | **28.4% / 1.54%** |
| blend | 5% | 0.81 | 46.3% / 4.84% | 36.6% / 2.57% |
| blend | 10% | 0.77 | 58.9% / 9.58% | 54.1% / 8.79% |

Every row, every threshold and a breakdown by request type: [`results/multiturn-2026-12-17.json`](results/multiturn-2026-12-17.json).

What this shows:

- **Last-message keys fail on follow-ups.** At a 0.90 threshold, 78% to 79% of follow-up requests got another conversation's answer, while standalone questions got none wrong. No threshold brings the overall wrong rate under 37.6%.
- **Conversation-aware keys fix most of it.** With `blend` keys at 0.85, follow-ups get 2.4% to 3.9% wrong answers, and the cache serves 35% of all traffic at 1.7% wrong.
- **The learned threshold meets the target without tuning on `blend` keys**, at all four targets. It serves 4 to 10 points less than a threshold tuned on the test data, which is the price of not knowing the answer in advance. On `context` keys it overshoots the 5% and 10% targets.
- **Thresholds cannot rescue bad keys.** With `query` keys the learned policy still serves 12% wrong answers at a 2% target: a wrong cached answer is invisible until a later check catches it, and the same words keep meaning different things.
- **Lots of headroom.** Only 120 distinct intents means 96% of requests could be served in principle. The gap between 35% and 96% is where better keys and per-entry thresholds should go next.

## Run it

```bash
export APP_API_KEYS="demo:$(openssl rand -hex 24)"   # tenant:key pairs, comma separated
export KEY="${APP_API_KEYS#demo:}"
docker compose up --build
```

```bash
# before calling the model
curl -s localhost:8080/api/cache/lookup -H "X-API-Key: $KEY" -H 'Content-Type: application/json' \
  -d '{"context":["how do I sort a list in Python"],"query":"and in Go?"}'
# {"hit":false,"decision":"miss"}

# after the model answers
curl -s localhost:8080/api/cache/record -H "X-API-Key: $KEY" -H 'Content-Type: application/json' \
  -d '{"context":["how do I sort a list in Python"],"query":"and in Go?","answer":"Use slices.Sort(xs)"}'

curl -s -H "X-API-Key: $KEY" localhost:8080/api/cache/stats
```

When a lookup misses but returns `nearestEntryId`, pass it to `record`: that is the label the threshold learns from. The service computes the similarity itself from the stored keys, so a client cannot feed it a false one.

| Setting | Default | Meaning |
|---|---|---|
| `answercache.strategy` | `blend` | `query`, `context` or `blend` |
| `answercache.delta` | `0.02` | Target share of requests that get a wrong cached answer |
| `answercache.explore-rate` | `0.05` | Share of would-be hits still checked against the model |
| `answercache.max-entries` | `50000` | Entries kept per tenant; the oldest is dropped first |
| `answercache.max-labels` | `100000` | Threshold labels kept per tenant; the oldest is dropped first |
| `APP_API_KEYS` | none | `tenant:key` pairs; required |
| `APP_MAX_REQUEST_SIZE` | `1MB` | Larger bodies get 413 |

## Security and errors

- **API keys and tenants.** Every call except `/actuator/health` and `/actuator/info` needs an `X-API-Key` header. Each key is a tenant with its own cache and its own learned threshold, so one tenant's cached answers are never served to another. The service refuses to start without a key; only SHA-256 hashes are kept and comparison is constant time.
- **Bounded memory.** Entries and threshold labels are capped per tenant, and request bodies over the size limit get 413, declared or chunked.
- **Errors.** Every error is an RFC 9457 problem response. Validation errors list every bad field; unexpected errors are logged with an id and answered with a generic 500.

## Reproduce the results

```bash
python3 datasets/multiturn/build_multiturn.py
mvn -B -DskipTests package
java -jar target/answercache-0.1.0.jar --spring.profiles.active=eval \
  --eval.requests=datasets/multiturn/requests.json --eval.out=results/my-run.json
```

Takes a few minutes on a CPU.

## Tests

```bash
mvn -B verify
```

Unit tests cover vector maths, key building, the cache's hit and record paths, the threshold policy (including a 20,000-request simulation that must stay under its target) and the evaluation simulator. The integration test boots the app with the real embedding model and runs the lookup, model call, record loop over HTTP.

## Limitations

- The test stream is generated from templates and is far more regular than real chat.
- The "model" in the evaluation is an oracle that returns the intent, and answers are compared by exact text. Real answers vary in wording, so production use needs an embedding or LLM judge to decide whether two answers match.
- The target is not a formal guarantee: requests in a conversation are not independent, which is exactly the assumption vCache's proof needs.
- Storage is in memory with exact nearest-neighbour search.

## Roadmap

1. Real multi-turn conversations instead of templates, and an answer-equivalence judge.
2. vCache's per-entry sigmoid as a third policy, for a direct comparison on multi-turn traffic.
3. Redis or pgvector storage with an approximate index, TTLs and invalidation.
4. An OpenAI-compatible proxy endpoint, so a chat app can use the cache by changing one URL.
5. Per-tenant namespaces and Micrometer metrics for hit rate, wrong-answer rate and model calls saved.

## References

- vCache: [arXiv 2502.03771](https://arxiv.org/abs/2502.03771)
- ContextCache: [arXiv 2506.22791](https://arxiv.org/abs/2506.22791)
- MVR-cache: [arXiv 2605.24914](https://arxiv.org/abs/2605.24914)
- GPTCache: [github.com/zilliztech/GPTCache](https://github.com/zilliztech/GPTCache)
