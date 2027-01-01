# Coach rules and the research behind them

The coach is a fixed set of rules that runs on the phone. It suggests; the person accepts. General guidance, not medical advice.

## What the plan gives each week

The four workouts are balanced across the whole body, for three or four workouts a week. Each is estimated at 31–33 minutes, including a warm-up and changing plates, because the owner has 40 at most. Weekly sets, counting a helping muscle as half a set:

| | Back | Glutes | Biceps | Triceps | Side shoulders | Chest | Quads | Abs | Rear shoulders | Hamstrings |
|---|---|---|---|---|---|---|---|---|---|---|
| Before 4.5, four workouts | 10 | 17 | 11 | 11 | 15.5 | 7 | 8 | 2 | 3 | 3 |
| Now, four workouts | 13 | 10.5 | 12.5 | 12.5 | 11.5 | 10 | 6 | 6 | 5 | 4 |
| Now, three workouts | 9.8 | 7.9 | 9.4 | 9.4 | 8.6 | 7.5 | 4.5 | 4.5 | 3.8 | 3 |

Hamstrings stay light in a three-workout week and there is no direct calf work; both are trade-offs for time. Which muscle a set counts towards is our own judgement (`works` in `web/index.html`).

## Rules

| Rule | Why |
|---|---|
| A goal muscle should get 10 or more sets a week, any other at least 4 | More sets build more muscle, with shrinking returns. [Pelland et al.](https://sportrxiv.org/index.php/server/preprint/view/460) put the minimum at about 4 weekly sets and the most efficient range at 5–10, counting helping sets as half. [ACSM's 2026 update](https://acsm.org/resistance-training-guidelines-update-2026/) suggests about 10 per muscle. |
| No more than 5 sets of one exercise per workout | Our own cap, to keep sessions a sensible length. |
| Ask how many reps were left after the last set; 3 or more counts as 2 extra reps | Sets closer to failure build more muscle, while strength gains are similar ([Robinson et al.](https://sportrxiv.org/index.php/server/preprint/view/295)). People underestimate what is left by about one rep ([Halperin et al.](https://cris.iucc.ac.il/en/publications/accuracy-in-predicting-repetitions-to-task-failure-in-resistance-/)), so crediting 2 is cautious. |
| Easy sets are not a plateau | Without effort there is nothing to reset from, so the coach asks for harder sets first. |
| Add reps, then weight | Both build similar muscle ([Plotkin et al.](https://peerj.com/articles/14142)), so reps can carry progress when the next weight is a big jump. |
| Rest at least 60 seconds | Resting over 60 seconds has a small benefit; over 90 adds little ([Singer et al.](https://www.frontiersin.org/articles/10.3389/fspor.2024.1429789/full)). Rests of 45 seconds became 60. |
| Overhead triceps extensions beside pushdowns | In 21 people over 12 weeks, triceps grew about 20% training overhead and 14% with the arm at the side ([Maeo et al.](https://www.pubmed.gov/35819335/)). |
| Stop at the cable machine's 72 kg (`CABLE_MAX`) and ask for reps instead | It is the machine's limit. If more has been chosen or logged on any cable exercise, the limit is wrong and is ignored. |
| Keep opposite-muscle supersets | Similar growth in about 37% less time, though long-term evidence is thin ([meta-analysis](https://pmc.ncbi.nlm.nih.gov/articles/PMC12011898/)). |
| No scheduled deload weeks | A planned week off mid-programme did not help growth and cost some strength ([Coleman et al.](https://pubmed.ncbi.nlm.nih.gov/38274324/)). The coach eases off only in response to a plateau, pain or time away. |
| Keep squats and lunges beside hip thrusts | Hip thrusts and squats grew glutes similarly, but squats grew thighs more ([Plotkin et al.](https://www.pubmed.gov/37877099/)). |
| "Short on time" takes one set off each exercise and drops none | Fewer sets still build muscle, and every muscle stays covered. The coach treats a short session as complete, so weights can still go up, and the weekly totals keep describing the full plan. |
| Bar weights are the plates on one side, dumbbell weights the plates on one dumbbell; the bar itself is never counted | The owner never counts the bar. The coach compares like with like, so progress is unaffected as long as the same bar is used. That is how the owner logs them. Two 15s and four 10s are assumed, and enough of the rest: a pair of dumbbells never uses 15s and gets the 10s before the bar does. |
| Pain, or over 21 days away: start about 10% lighter | Our own caution, not a research threshold. After pain, the coach will not send the person back to the weight that hurt as an "old best". |
