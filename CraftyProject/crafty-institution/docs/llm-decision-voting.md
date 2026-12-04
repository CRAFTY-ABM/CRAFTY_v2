# LLM decision voting

Set the number of samples in the **main CRAFTY run YAML**:

```yaml
llm_decision_samples: 10
```

This positive integer applies to every LLM institution and scope. Omission defaults
to 1, preserving single-response behavior. Fuzzy institutions are unaffected.
Use the rebuilt institution JAR on the HPC and add this key to each input config.
The existing SLURM submission and R analysis scripts continue to work: each CRAFTY
run still exports one selected policy vector at each decision year.

At a scheduled decision, all samples start with the same complete prompt and model
data. Calls run in parallel, with one client per sample. Each sample has its own
existing `retry_count` allowance (maximum attempts); a successful retry contributes
one vote, not an additional vote. With 10 samples and 4 attempts allowed, a decision
can make up to 40 requests if responses fail validation. Several concurrent HPC jobs
or institution scopes multiply the number of simultaneous requests.

## Selection

Only responses containing every expected policy, no unexpected policies, and finite
numeric values can vote. JSON key order, reasoning text and numeric formatting do
not distinguish vectors; `1` and `1.0` match, as do positive and negative zero.
Other numeric values are compared exactly, without rounding or tolerance.

1. Count repetitions of each **complete policy vector**. The highest count wins.
2. If all vectors are unique, score each sampled vector by summing how many valid
   samples contain its value **for that same policy**. For example, if a vector's
   first value occurs 6 times and its second occurs 4 times, its support is 10.
   Counts include the candidate's own sample and all duplicate samples.
3. For a tie in exact votes, use element support; if still tied, use ascending numeric
   lexicographic order with policy IDs sorted alphabetically. This last rule favors
   smaller values at the first differing policy, but does not depend on completion
   order. If several responses share the winning vector, retain the response with
   the lowest sample number.

The applied vector always comes from one actual response. The code never combines
individual policy modes into a new vector. The winning change is accumulated and
applied once, using the existing institution policy multiplier.

Invalid/exhausted samples are excluded; a warning and audit record show the reduced
sample count. If none are valid, the existing zero-change fallback preserves the
previous effective policies. All failed attempts are archived. Unexpected worker
failures stop the step before policy application. Collection waits for the workers;
the former outer five-minute timeout no longer allows the model to move on while
requests are still running. Request timeouts remain the LLM client's responsibility.

## Outputs

Existing policy CSV files keep their names and format. The selected response stays
in `LLM_outputs/<scope>/<institution>/<year>.txt`, with the complete original prompt
and resulting effective policies. The vote audit uses the same year label as that
file (the existing convention is simulation output year minus one):

```text
LLM_outputs/<scope>/<institution>/votes/<year>/
  summary.json       # requested/valid/failed samples, all vectors and votes, winner,
                     # element support, sample IDs, tie rules, original prompt/model
  vectors.csv        # one row per unique valid vector; selected flag and both scores
  selected.json      # selected sample, exact response and all its retry attempts
  archive/
    sample-002.json  # every other sample, including failures and duplicate vectors
    ...
```

There is no `selected.json` or selected response text for an all-failed decision.
No vote audit is generated between scheduled decisions. Each archived attempt
contains its actual prompt, response, validation status, and error category. API
keys and provider exception messages are not included in the audit.

Voting makes selection deterministic **given the sampled vectors**, but it does
not guarantee identical runs: fresh LLM calls can yield different sample sets.
Keep running replicate experiments to measure whether voting reduces variability.
