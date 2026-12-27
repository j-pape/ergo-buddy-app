# Shared between the apps and the website

| Folder | What |
|---|---|
| `workout.schema.json`, `examples/` | the workout exchange format |
| `library/` | the workout library of the app, written by `:core` (`WebLibraryExportTest`, `-PexportLibrary=true`) |
| `fixtures/analysis.json` | the figures the website calculates for the examples and the library; the app must calculate the same |
| `schedule.schema.json`, `schedule-examples/` | a training schedule made elsewhere, and which example must give which result |
| `schedule-limits.json` | the limits such a schedule is judged by, written by `:core` from its own planner (`ScheduleLimitsTest`, `-PexportScheduleLimits=true`) |
| `sync/examples/` | messages between app and website for the optional account |
| `group/fixtures/` | messages and behaviour of groups and the draws of Bingo, written by `:core` |
| `share-images.json` | the values on the share images of a training |

The values in the examples are made up.
