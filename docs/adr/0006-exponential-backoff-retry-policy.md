# ADR-006: Retransmission with Exponential Backoff and Jitter

* **Status**: Accepted
* **Date**: 2026-10-26
* **Author**: António Nascimento

---

## 1. Context

SMS submission can fail transiently (radio conditions, congestion), returning `ERROR` or `+CMS ERROR: 500`. Immediate retransmission in a tight loop increases the load on the modem and on the network, and synchronised clients retrying at the same instants collide again.

## 2. Decision

`RetryPolicy` repeats an operation until its final result code is `OK`, with:

1. a configurable number of retries (3 by default);
2. an exponential waiting time before retry *k*: `min(initialDelay × 2^(k−1), maxDelay)`, i.e. 500, 1000 and 2000 ms with the defaults (maximum 8000 ms);
3. a uniform random jitter of ±100 ms added to each wait.

The random source and the waiting function are injectable, so the behaviour is verified deterministically (tests K05–K06). The policy is exercised end to end with the fault-injection extension ([ADR-011](0011-fault-injection-and-deterministic-testing.md)).

## 3. Consequences

### Positive
* Transient failures are recovered without immediate retransmission storms.
* Errors reported as `+CME ERROR` or `+CMS ERROR` are recognised as failures.

### Negative
* Under a persistent failure the final error is reported only after all retries (about 3.5 s with the defaults).
