---
name: pre-merge-project-review
description: Review a SCMobiGlas change before merge for correctness, regression risk, requirements alignment, OSS/full separation, cross-platform boundaries, security, and verification gaps.
---

# Review before merge

1. Read the actual diff and `docs/agents/pre-merge-review.md`.
2. Read only the requirements, ADRs, and change artifacts that directly constrain the diff.
3. Inspect affected tests and run the smallest relevant verification, broadening based on risk.
4. Report actionable findings first with file and line references; distinguish defects from unverified risks.
5. Check that stable behavior changes updated `docs/requirements/`, and that behavior-preserving changes state an explicit audit conclusion.
6. If no findings remain, state that clearly and list residual testing or platform gaps.
