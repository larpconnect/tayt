---
name: tayt-markdown
description: Write and revise human-facing engineering, admin, and user Markdown docs. Use for guides, runbooks, and overviews—not changelogs or raw snippets.
---

# Skill: Documentation in Markdown

For use when writing or modifying markdown files meant for human use. 

## General Principles

1. Broadly speaking, documents may be for one of three audiences:
  1. Written for **developers**. These may presume a background in software engineering, java, gradle, spring, etc and are written for people making changes to the actual source code of the system. 
  2. Written for **administrators**. These may presume a background in systems engineering, docker, kubernetes, S3, etc and are written for people who need to maintain a deployment in production. 
  3. Written for **users**. These may presume no background in either of the above, but may assume familiarity with the subject matter and general terminology.
2. All three audiences may be presumed to be familiar with the subject matter and terminology. Some documents may be written for more than one audience, but this is going to be the exceptional case: most will have a single target audience in mind. 
3. In general documents should be written to be between 250 and 1250 words, not including source code, examples, or diagrams. It should be written for a 9–10th grade reading level.
4. Large continuous blocks of text should be avoided, breaking things up with sections, diagrams, and bullet points.
5. Markdown should follow github-flavored markdown best practices and guidance. Diagrams may be written with mermaid.js.
6. Language should be simple and human. The focus should be on making the language clear, concise, and precise even for complex subjects.
7. Avoid excessive specificity, especially when the exact values can be found elsewhere in the code and do not matter.
8. Do not explain things that do not matter for a reader in the future and that simply relitigate historical decisionmaking, e.g., you do not need to explain that we do not use Guice when the project says that it uses Spring.
9. Headers should be used structurally to indicate relevant sections of the document.
10. Diagrams should be clear and readable when rendered on a standard tablet monitor without scrolling.
11. Avoid semicolons. Split the sentence into two sentences.
12. Read the `glossary/` files and use them along with the `glossary` skill as appropriate.
13. Do not include a version history in the document unless specifically asked to do so. That's what `git` is for.
14. Always use the oxford comma when called for.
15. Instead of using em-dashes prefer either splitting the sentence into two or using parentheses.
16. Avoid excessive emphasis: **emphasis** may be used when needed, but should be used sparingly.

## Audiences

### Developer Docs

- ADRs may be mentioned **inline** and **sparingly**.
- Avoid discussing specific source code files: focus at the level of modules or, if more specificity is required, packages. Specific configuration files may be discussed, however. If a file **must** be referenced then it should be linked to directly. 
- Do not repeat things that are canonically represented in the source code.
- Developers will want to know how to make changes or debug issues in the source code. This is their primary focus.
- Presume only a basic setup using docker compose on a single machine. 

#### Examples

**CUT**:

```markdown
Attach an EBS `gp3` volume, edit `/etc/systemd/system/worker.service`, and verify IAM instance roles.
```

Developers will only rarely have a full running copy of the system to go against. While it can happen, this will be the exceptional case and in most of those cases they will be relying directly on sysadmin's documentation. 

**KEEP**:

```markdown
## Local Queue Setup

Run the worker against the local broker and inspect dead-letter payloads in tests.
```

### System Administrator Docs

- ADRs should **NOT** be mentioned. 
- Do not discuss specifics of the source code or implementation. Keep that discussion high level and focused on the "what it does" and "why it does it." Instead focus on the way that the system is configured, deployed, and otherwise administered.
- Individual configuration files may be referenced. Presume either a fully running system or a desire to get to a fully running system. 

#### Examples

**CUT**:

```markdown
Check `RetryPolicy` in `OrderController.java` to confirm idempotency keys before isolating.
```

This references the actual code and design which will both drift **and** is not focused at a level that sysadmin is likely to either care about or be able to do anything with. 

**KEEP**:

```markdown
## Draining a Node

Isolate the node and wait for active pods to finish before restarting the host.
```

Preparing a node to be shut down is far more in a sysadmin's wheelhouse.

### User Docs

- **DO NOT** mention ADRs, configuration files, HTTP headers, or source code locations.
- Focus is on someone who is logging in to a running system. Presume a fully running system in a production deployment.

#### Examples

**CUT**:

```markdown
Set `DB_LOCK_TIMEOUT=5s` and verify `kubectl rollout status` before exporting.
```

This is a sysadmin's view into the world and a user will **not** care about it. 

**KEEP**:

```markdown
## Prerequisites

You need an active account and permission to export reports.
```

This is a good example of something a user can and might care about and can do something about.

### Multiaudience Docs

When a document is intended for multiple audiences it should be **readable** by all intended audiences, but may require deeper knowledge to **execute** or **change** parts of it. For example, a document that is meant to describe a wipeout process should be **readable** for users without significant technical expertise, but it may contain runbook information on how to execute it that can only be done by a system administrator, or details on how the wipeout is managed that would be mainly relevant to a developer. 

## Document Structure

1. Include frontmatter naming the document and providing 1-3 sentences of description, sufficient for someone to know whether this is the document they are looking for.
2. Start with one to four sentences giving a high level overview of the subject matter being discussed. This is essentially an executive summary, but it is **not** a preamble: it does not need to explain the context or intent behind the document, just provide a high level summary.
3. Focus on an "inverted pyramid": the most salient information at the top, more detailed information or more niche applications of information the deeper you go. A reader should be able to tell if this is the document they need almost immediately, and most of their use cases should be answered as quickly as possible.
4. While headers should be used structurally, avoid overly deep nesting. This is usually an indication that the document should be split into multiple parts or should, at a minimum, be restructured.

### Frontmatter and Introduction Example

**AVOID**:


```
This document was written after the Q3 auth outage to explain why we replaced our legacy session cache with rotating queue tokens.
```

**GOOD**:

```
---
title: Rotating Queue Tokens
description: Explains how queue tokens rotate and when to trigger a manual refresh.
---

Queue tokens expire every hour and refresh automatically before a request fails. Use manual rotation only during key compromise or incident recovery.
```

## Specific Patterns

### Name a thing and use the name of that thing

If something is called a "queue" then always call it a "queue." If something is called an "Initialization Cache" then always call it an "Initialization Cache." Do not reach for synonyms or alternative phrasing to describe the same thing when referencing it repeatedly in a document: stick with the language and conventions established, especially the language established in the `glossary/`.

You may presume readers share a a common vocabulary with the `glossary`.

#### Example

**AVOID**:

```markdown
The player will have the ability to download their packet…

[…]

The player's download materials…

[…]

The file with the player's resources…
```

**BETTER**:

```markdown
The player will have the ability to download their packet…

[…]

The player's packet…

[…]

The file with the player's packet…
```

### Two and three item lists

Avoid in general. Express these in prose wherever possible. For lists of items longer than 3 items then it will frequently be worth breaking it into a list. Two item lists can be preserved when the items have very specific caveats, especially if those caveats take up significant space. 

There is an exception here where the list is enumerating commands, has significant caveats, or is definitional.

#### Example

**AVOID**:

```markdown
Types of fish:

- Red fish
- Blue fish
```

**BETTER**:

```markdown
There are red fish and blue fish.
```

**BEST**:

```markdown
There are red and blue fish.
```

#### Example With Two

**GOOD**:

```markdown
- **Reset token:** Revokes active sessions immediately.
- **Rotate secret:** Keeps current sessions alive until expiry.
```

## Negative Examples

| Negative Example | What's wrong with it? | Better Example |
-------------------------------------------------------------
| `./gradlew` (Gradle `9.9.4`)   | People need to know about `./gradlew`, but they do not need to know about the specific version of gradle being used, and they can infer that it is gradle from the wrapper. | `./gradlew` |
| Source code files `foo/bar/baz.java`, `org/example/bar.java` | Source code files will almost always fall out of sync. Refer instead to either the module or more broadly to the feature, or omit the specificity entirely | `:api` or omit entirely |
| Putting a horizontal line (`---`) between sections | No need to double indicate the section. | Just the new section is sufficient. |
| `Port 8081` | Drifts from configuration easily, does not document environment variables. | Use the environment variable with a default, or just the environment variable. Could be used for a specific example, but should not be included in a situation where it could conceivably be different. |
| Workers retry failed jobs three times; however, we moved away from RabbitMQ last year so those retries now land in the dead-letter queue. | Excessive use of semicolons. | Workers retry failed jobs three times. After the third failure, the job moves to the dead-letter queue. |
| The migration will run (files `V1…`, `V2…`, `V3…`) | The files are documented in source code and don't need to be repeated in markdown | "The migration will run…" |
| `FooProcessor.java` | If a file **must** be referenced then link to it directly | Either omit entirely or link to it: `[the foo processor](./path/to/file/FooProcessor.java)` |

## Specific Guidance around Special Cases

### Runbooks

Runbooks are a special case that should be written extremely tightly:

- Focus on bulleted lists, even when the general guidance would be to write them in prose
- Commands should be written out using `shell` markdown blocks.
- Optional commands should be clearly labeled as such.
- Expected output should be described briefly and clearly.

Above all else runbooks should be **clear, concise, and precise** beyond even the expectations for other documents. 

### READMEs

Should generally follow [this readme template](https://github.com/jehna/readme-best-practices/blob/master/README-default.md), noting our license (Apache 2) at the bottom. 

Language should focus on being **clear and unambiguous** and should be focused on getting someone up and running with the software in a development capacity as quickly as possible, as well as explaining to multiple audiences what the project even is doing and what its goals are.

It should **NOT** reference ADRs or get too in the weeds in the code.

