# Plans that move with the runner

**Built on 28 December 2026, all but the last point.** Research on how to make plans better and less static than other apps', and what came of it. It builds on [plans that fit the runner](2026-12-24-plans-that-fit-design.md), whose principles stay: fixed rules, no AI, no predicted times. One is new: a fast run makes the plan's paces faster by itself, and the runner can take that back. Everything else still asks first.

## What other apps do

| | What moves | What doesn't |
|---|---|---|
| Runna | Paces, after a clear trend in its own speed sessions ([paces](https://support.runna.com/en/articles/18492024-what-are-pace-insight-recommendations-and-how-do-they-work)). The calendar, after more than three missed workouts or a week ([realignment](https://support.runna.com/en/articles/10026375-how-to-use-the-plan-realignment-feature)). 3 to 14 easier days when the runner says so ([unwell](https://support.runna.com/en/articles/12809806-feeling-unwell-how-to-adapt-your-training-plan)). Paces on hot days ([a review](https://www.runningwestwardho.co.uk/post/runna-adapt-for-heat-review)) | Free runs don't count for paces, nor do hills, weather or sleep. Only the paces change, the sessions stay. A realignment can't be undone |
| Garmin | Workouts change from day to day with fitness, sleep and recovery | Needs its watch. Its help page couldn't be read, so this is from reviews |

Runna was in the news in February 2026 for plans some runners found too hard, and added ways to tone them down ([report](https://the5krunner.com/2026/02/21/runna-ai-marathon-training-injury/)). No study shows its runners get hurt more often than others.

## What the research says

| Finding | How sure |
|---|---|
| Training looked at twice a week (sleep, how it feels, heart rate at a pace) and then raised, kept or lowered: 10 km 6.2 % faster against 2.9 % with a fixed plan. 55 % of the decisions kept it, 35 % raised it, 10 % lowered it ([trial](https://pmc.ncbi.nlm.nih.gov/articles/PMC9473708/)) | One trial, 30 runners |
| Heart rate variability alone gives a small gain that could be chance ([meta-analysis](https://pmc.ncbi.nlm.nih.gov/articles/PMC8507742/)) | Several trials |
| The fastest stretches of ordinary runs show the level: marathon times within about 8 % ([25,000 runners](https://pmc.ncbi.nlm.nih.gov/articles/PMC7664951/)). Nobody can tell whether a stretch was all-out, so it can show too low a level | Large, not checked in a lab |
| Each degree of heat (WBGT) outside 7.5 to 15 °C costs 0.3 to 0.4 % ([1,258 races](https://researchsystem.canberra.edu.au/ws/portalfiles/portal/54700390/Effects_of_Weather_Parameters_on_Endurance_Running.19.pdf)) | Large, but mostly very fast athletes |
| One run more than 10 % longer than the longest of 30 days: 64 % more overuse injuries. Weekly jumps and the acute:chronic ratio showed no such link ([5,205 runners](https://pmc.ncbi.nlm.nih.gov/articles/PMC12421110/)) | Large, observed only |
| A week or more without running before a marathon: 5 to 8 % slower ([Strava data](https://pmc.ncbi.nlm.nih.gov/articles/PMC9871827/)) | Large, observed only |
| Heavy strength training makes running cheaper ([31 studies](https://pmc.ncbi.nlm.nih.gov/articles/PMC11052887/)) | Moderate to low |

No trial was found that shows an app's changing plan beats a fixed one on both speed and injuries.

## What was static in ours

- A fast 3 or 5 km doesn't reach a plan that is running. Only its own tempo and interval sessions move its paces. A 3 km counts through its fastest mile alone.
- The plan is judged only when something goes wrong, and then changes a whole step at once.
- Repeats follow a ladder written on the first day, however the last ones went.
- A hot or hilly run counts as a slow one, so it can lower the paces for no reason.
- "I only have 30 minutes today" has no answer.

## What it does now

**Every run counts** ([PlanKeeper](../../../backend/src/main/kotlin/io/streethold/backend/training/advice/PlanKeeper.kt), [RunLevel](../../../backend/src/main/kotlin/io/streethold/backend/training/engine/RunLevel.kt)).
- Each run outdoors is looked at once, planned or not: of its stretches from a mile to a marathon, the one that takes the most shows the level. A treadmill doesn't count, nor does a run added by hand.
- When that level is better than the plan's paces, tempo and intervals get faster by themselves, by at least 5 seconds and at most 8 % a run. Easy stays easy, and the race keeps its pace.
- A card on Plan says which run did it and what changed, with an Undo. Deleting the run takes it back too.
- A run never makes the plan slower. It is left alone during a break, with pain, for a first 5K and for plans by heart rate.

**Fair in heat and hills** ([Hills](../../../backend/src/main/kotlin/io/streethold/backend/training/engine/Hills.kt), [Heat](../../../shared-contracts/src/commonMain/kotlin/io/streethold/contracts/workout/Heat.kt)).
- Uphill counts 3.5 % for each percent of grade and downhill gives back about half: Daniels' 12 to 15 and 8 seconds a mile ([read second-hand](https://livestrong.com/article/533573-running-up-hills-vs-flat-time)). Uphill counts only on runs from a watch: a phone's height jumps about.
- Heat costs 0.3 % for each degree it feels above 15 °C, at most 6 %. The server keeps a day of past hours of its forecast to know how warm a run was.
- A hard session is judged after both are taken out, so neither slows the plan down.

**A look at every week** ([PlanAdvisor](../../../backend/src/main/kotlin/io/streethold/backend/training/advice/PlanAdvisor.kt)), on Sunday once the day's run is done, or on Monday.

| Last week | Next week |
|---|---|
| At least 90 % run, a run felt easy, nothing against it | Up to two runs 5 minutes longer, within the limits below |
| Under 75 % run, or two signs against it | Easy and long runs 15 % shorter, one hard run at most |
| Anything else | Stays as planned |

The signs: a run felt too hard, a hard run missed, a hard run slower than asked, three rough nights. A hard run that was missed or too slow comes again in place of the next of its kind. It is a card with one reason and one yes. A first 5K has none, and a recovery week or one before the race isn't changed.

**Today is different** ([Today](../../../backend/src/main/kotlin/io/streethold/backend/training/engine/Today.kt)), on the page of today's run. Each can be put back.
- Less time (from 15 minutes): the hard part stays as long as it can.
- Tired: a hard run becomes an easy one, any other gets 30 % shorter.
- Treadmill: hills become an incline, and each pace also stands as a speed.
- Hot day, offered from 22 °C felt: every pace is eased by what heat costs.

**A test run.** In the week after each recovery week, 12 minutes as far as you can take the place of a hard session, so the plan knows and doesn't guess. Not in the first weeks, nor at the peak or in the last three weeks before a race. Plans made before this get them when they are built anew.

**The limits stay above all of it:** a long run at most a tenth longer than the longest of 30 days, a week at most a tenth more, two hard runs a week.

**Later:** small races inside a plan, a hilly race, how much a long run fades at the end.

## Not worth building

- A language model that writes the plan: it can't be checked, and the same answers would give different plans.
- An injury forecast: the one study found was only somewhat better than chance, and was read second-hand.
- Predicted race times.
- Hard or easy days by heart rate variability alone.
