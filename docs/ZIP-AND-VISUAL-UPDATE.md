# ZIP and visual update

Current behavior and evidence are documented in [the feedback implementation report](../research/feedback-implementation.md).

ZIP examples:

```
Aumakua_.../
  1.jpg
  1.txt
  2_1.jpg
  2_2.mp4
  2.txt
  manifest.csv
  manifest.json
```

Every post gets a text file, even with an empty caption. Profile and collection feeds follow server continuation cursors without a post-count cap. Multi-megabyte job payloads are stored in private files rather than WorkManager Data or Room rows. Network restrictions and available device resources still apply.
