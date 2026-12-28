# Plans that move with the runner

**Proposed, nothing here is built yet.** Research from 28 December 2026 on how to make plans better and less static than other apps'. It builds on [plans that fit the runner](2026-12-24-plans-that-fit-design.md), whose principles stay: fixed rules, no AI, no predicted times, and nothing changes without the runner's yes.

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

## What is static in ours

- A fast 3 or 5 km doesn't reach a plan that is running. Only its own tempo and interval sessions move its paces. A 3 km counts through its fastest mile alone.
- The plan is judged only when something goes wrong, and then changes a whole step at once.
- Repeats follow a ladder written on the first day, however the last ones went.
- A hot or hilly run counts as a slow one, so it can lower the paces for no reason.
- "I only have 30 minutes today" has no answer.

## What to build, in this order

1. **Every run counts.** Efforts of 3 km count too. When a run shows a better level, the plan offers new paces, and a target gets a new length. A run only ever raises the level; slower sessions lower it as they do now.
2. **Fair in heat and hills.** Climbs and heat are taken out before a run is judged, and a hot day's paces are eased beforehand from our own forecast.
3. **A look at every week.** On Sunday: what was run, how it felt, what is next. Next week goes a little up, stays or goes a little down, with the reason in one sentence and one yes. The ladder follows: done well, the next step; not done, the same again.
4. **Today is different.** Less time, tired, or a treadmill: today's run is remade at once and keeps what matters most in it.
5. **A check run.** Every four to six weeks a 3 or 5 km run hard takes the place of a hard session, so the plan knows and doesn't guess.
6. **Later:** small races inside a plan, a hilly race, how much a long run fades at the end.

The limits stay above all of it: a long run at most a tenth longer than the longest of 30 days, a week at most a tenth more, two hard runs a week.

## Not worth building

- A language model that writes the plan: it can't be checked, and the same answers would give different plans.
- An injury forecast: the one study found was only somewhat better than chance, and was read second-hand.
- Predicted race times.
- Hard or easy days by heart rate variability alone.
