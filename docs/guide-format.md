# Session guide format

One `README.md` per session holds both the study notes and the hands-on labs. It is arranged in two marked
parts so that a person can read it top to bottom on GitHub, and the learning portal can show the parts as its
two tabs, **Study Notes** and **Hands-on Lab**, if the guide is published there.

`python3 tools/check_guide.py <session folder or README.md>` checks a guide against this page.

## The skeleton

```markdown
# D1-S1 · The plain-Java backend and the Spring container

**The hand-written wiring becomes a Spring application.** Day 1 · Session 1 · 120 minutes · about 105 minutes
of labs · runs: the ShopCentral backend on port 8080

<!-- portal:study-notes -->

## 1 · The plain-Java backend and its wiring
### The composition root
### What a container would do for us

## 2 · The container: configuration classes and component scanning
### …

## Interview questions

<!-- /portal:study-notes -->

<!-- portal:hands-on-lab -->

## What you ship today
## Feature brief
## Before the session
## Lab 1 · The plain-Java backend (15 min)
### Problem
### Concept
### Steps
### Verify
### Watch out
### Challenge
### In the real world
## Lab 2 · The container: `@Configuration`, `@Bean`, `@Component` (25 min)
### …
## Ship it
## Wrap-up: what you can now do
## Next session
## Troubleshooting

<!-- /portal:hands-on-lab -->
```

## Rules

**The header.** One `#` title, `<CODE> · <session title>`, then the journey line and the facts line. Nothing
else comes before the first marker. The portal shows this header above both tabs.

**Part 1, study notes** (`<!-- portal:study-notes -->` … `<!-- /portal:study-notes -->`).

- One `##` topic per lab, numbered to match: `## 2 · …` is what Lab 2 needs. A session may add a topic that
  has no lab (background, a comparison) after the numbered ones.
- Each topic stands alone: definitions, a table or diagram, the rule and its reason, short code that is
  *not* the lab's answer. `###` subtopics have descriptive names.
- No `TODO` markers, file paths of the starter, or step numbers here. A reader with no laptop can study it.
- The part ends with `## Interview questions`.

**Part 2, hands-on lab** (`<!-- portal:hands-on-lab -->` … `<!-- /portal:hands-on-lab -->`).

- Opens with `## What you ship today`, `## Feature brief` (with acceptance criteria) and `## Before the session`.
- One `## Lab N · <title> (<minutes> min)` per lab in the outline, each with exactly these `###` parts in this
  order: Problem, Concept, Steps, Verify, Watch out, Challenge, In the real world.
- **`### Concept` in a lab is a recap, not the lesson:** two to four lines and a link to the topic,
  `[Study notes §2 · The container](#2--the-container-configuration-classes-and-component-scanning)`. The trainer teaches the topic,
  then runs the lab.
- Closes with `## Ship it`, `## Wrap-up: what you can now do`, `## Next session` and `## Troubleshooting`.

**Headings and links.**

- Only one `#` in the file. Parts are marked by the comments, never by headings, so the `##` topics stay the
  navigation entries on GitHub and in the portal.
- Every `##` title is unique in the file, and so is every `###` title inside Part 1. (Part 2 repeats
  `### Steps` and the rest by design.)
- Links between the parts point only at `##` headings or at Part 1 `###` headings, using GitHub's anchor
  (lower case, punctuation dropped, spaces to hyphens). Never link to a lab's `### Steps`-style heading: its
  anchor carries a counter that changes when the file is split.
- The four marker comments are each on a line of their own, in the order shown, exactly as spelled.
