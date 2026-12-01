# Contributing

1. Branch from `main`: `feature/<short-name>`.
2. Keep pull requests small and linked to an issue.
3. Add or update tests with the change.
4. CI must pass (build, tests, scans) before merge.
5. One review from the other maintainer.
6. Commit style: `type: short summary` (feat, fix, docs, test, chore).
7. A design change updates the diagrams in [docs/uml/](docs/uml/) and the matching ADR in the same pull request.
8. Never commit secrets. Use environment variables.

## Branches and pull requests

Every change lands through a branch and a pull request, never a direct
push to `main`. One small change per PR keeps review fast.

## Commit credit

Work done with a partner keeps credit on the commit. The person who
commits is the author; each partner gets a trailer line at the end of
the commit message, one per line:

    Co-authored-by: Name <email>
