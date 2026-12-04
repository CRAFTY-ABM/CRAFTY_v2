# OpenAI sampling settings

For parallel calls and whole-policy-vector voting, see
[LLM decision voting](llm-decision-voting.md). Set `llm_decision_samples: 10` in the
main run YAML to take ten samples per scheduled decision; this works with every
configured LLM provider.

Set these fields in the main CRAFTY run YAML, alongside `llm_model_name`, not in
`institutions.yaml` or `targets.yaml`:

```yaml
llm_provider: openai
llm_model_name: gpt-5.4-nano
llm_temperature: 0.0
llm_reasoning_effort: none
```

`GptLlmClient` sends an explicit temperature when configured. Allowed values are
finite numbers from 0 to 2. `null` (the default) omits the parameter, preserving
the previous API-default behavior. Lower temperatures concentrate sampling on
more likely outputs; zero does not guarantee identical results across runs.

`llm_reasoning_effort` is optional and defaults to omission. Model support varies;
GPT-5.4 nano supports none (its default), low, medium, high, and xhigh. For GPT-5
reasoning with non-none effort, omit temperature. The client rejects an explicit
conflict rather than silently discarding experimental settings. The API remains
the authority for model-specific support, including older models that reject
temperature. These settings apply to the OpenAI client only.

For sensitivity to CRAFTY inputs, keep temperature and reasoning effort fixed,
use a fixed model snapshot when available, and repeat each scenario to estimate
LLM variability. CRAFTY's random seed does not seed OpenAI sampling. To study
temperature itself, vary it deliberately (for example 0, 0.3, 0.7, 1.0), holding
other settings constant and using repeated runs at each level.

References:

- https://developers.openai.com/api/docs/models/gpt-5.4-nano
- https://developers.openai.com/api/docs/guides/latest-model?model=gpt-5.4
