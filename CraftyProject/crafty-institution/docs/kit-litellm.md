# KIT LiteLLM keys in CRAFTY

Keys created in [MyLiteLLM](https://my.litellm.scc.kit.edu/apikeys) use the LiteLLM API, not the KI-Toolbox API. Set these fields in the main run YAML:

```yaml
LLM_provider: "kit_litellm"
LLM_model_name: "alias.simple-gpt"
LLM_API_KEY: "<MyLiteLLM key>"
```

`alias.simple-gpt` currently selects GPT-6 Luna. To pin that model, use `azure.gpt-6-luna`. The bare name `gpt-6-luna` is not the model ID listed by KIT. This provider sends chat-completion requests to `https://litellm.scc.kit.edu/chat/completions`.

For a key generated in the KI-Toolbox under Settings > Account, keep `LLM_provider: "via_KIT"`; it uses `https://ki-toolbox.scc.kit.edu/api/v1/chat/completions`.

You can check a MyLiteLLM key independently with the [KIT authentication test](https://www.zml.kit.edu/downloads/KI.Toolbox_API.pdf). If authentication succeeds but CRAFTY still fails, check the HTTP status and response from the Java client for a model-access, budget, or request-format error. Do not paste the key into logs or issue reports.
