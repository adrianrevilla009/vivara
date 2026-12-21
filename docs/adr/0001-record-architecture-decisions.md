# ADR 0001: Record architecture decisions

- Status: accepted
- Date: 2026-12-21
- Deciders: Claude Code (approval delegated by the owner)

## Context

Claude Code builds this platform across many sessions and has no memory
between them. Decisions that live only in a conversation are lost.

## Decision

Record every significant decision as a numbered ADR in `docs/adr/`, with
context, decision, alternatives and consequences. The decisions in
`docs/plan/plan.md` ("Decisions captured and assumptions" and "Decisions
closed") are the baseline and need no separate ADR unless they change. The
owner delegated ADR approval to Claude Code; the owner reviews them at each
phase exit.

## Alternatives considered

- Decisions only in the plan document: one large file is hard to diff and
  does not show when or why a decision changed.
- Wiki pages: not versioned with the code, invisible to pull requests.

## Consequences

Each PR that makes a decision carries its ADR, so review sees both. Old ADRs
are superseded, never rewritten.
