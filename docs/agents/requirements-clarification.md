# Requirements clarification checklist

Use only the questions that could materially change scope or acceptance:

- Which user, build flavor, and client platform is affected?
- What observable result should occur in the success, empty, offline, and failure paths?
- Is local fallback required, and may cached or stale data be shown?
- Does the change alter an API contract, stored-data format, authentication/session state, or compatibility promise?
- Does it cross the OSS/full boundary or risk exposing private integrations?
- Can it submit, delete, publish, spend, authenticate, or otherwise perform a consequential action? What confirmation is required?
- What existing behavior must remain unchanged?
- Which automated and manual evidence will establish acceptance?

Record confirmed answers and explicit non-goals in the current OpenSpec change or `docs/changes/<change>/requirements-clarification.md`. Keep unknowns visible; do not invent answers.
