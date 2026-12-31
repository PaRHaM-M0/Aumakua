# Draft — incorrect attribution / contributor statistics

This is a draft for the repository owner, not a submitted support request.
Do not describe this as a leaked secret or request sensitive-data deletion without grounds.

Repository: https://github.com/PaRHaM-M0/Aumakua

An automation identity in 18 historical commits used an email associated with an
unrelated account. Both author and committer fields are affected. The account
was not an intended contributor. The existing .mailmap has not corrected the
GitHub contributors display/API.

## Before sending

- Correct the actual author/committer metadata in the default branch and every
  controlled ref containing these commits, with coordinated backups/rewrite.
- Record the old-to-new commit mapping privately. Verify file trees did not change.
- Coordinate the existing release tag, open PR6 and historical PR refs.
- Wait approximately 24 hours after the history correction before concluding
  that contributor statistics are stale.
- Fill in the actual completed actions and timestamps below. At present the
  rewrite has NOT been performed; do not claim otherwise.

## Request after verified correction

After correcting the historical attribution on [actual date/time] and waiting
[actual elapsed time], the contributors graph/sidebar/API still shows the
unrelated account. Could you investigate stale contributor statistics and advise
whether a refresh is available for this repository? We understand that refreshing
statistics differs from purging old commit objects, and that non-sensitive data
purging may not be available. Please advise about any remaining read-only PR
references that affect the result.

We can supply the affected commit mapping through the support channel if needed.
No credentials or session cookies are relevant to this request.

## Limits

A support refresh is not a guarantee that old commit URLs, third-party clones or
all cached copies disappear. Do not delete dependency licenses or legitimate
third-party attribution as part of correcting an accidental automation identity.
