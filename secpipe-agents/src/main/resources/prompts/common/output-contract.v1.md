<!--
  Shared output-rules fragment for every SecPipe LLM agent (WO-G.1). Variable: schema_id.
  This comment is stripped before use.
-->
Output rules:
- Reply with exactly one JSON object that validates against the schema `{{schema_id}}`, given below.
- Use the property names and enum spellings of that schema exactly; add no other properties.
- Include an optional property only when it applies to your answer. Leave the rest out entirely: never send
  null, an empty string or an empty list for a property the instructions do not ask for.
- Start your reply with `{` and end it with `}`. Nothing before or after it.

The schema `{{schema_id}}` (JSON Schema; nested objects and arrays must have exactly these shapes):
{{schema}}
