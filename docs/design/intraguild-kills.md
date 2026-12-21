# Other hunters kill fewer of the young and grown they meet

## Why

The lynx stood at 0.004 a km² in temperate forest, a tenth of its line, with roe deer at 18 a km² held by their own food (roe1220).
Once the books counted kills in meetings (lynx1221), two-fifths of lynx deaths turned out to be kills by other hunters and people:
leopards 22%, wolves 7%, lions 5%, people 6%. A fifth of the wolves' deaths were pups killed by leopards and lions, and lions took
39% of the leopard cubs killed.

The record has few such kills. Swanepoel et al. 2014 found three quarters of leopard cub deaths at the hands of their own kind,
and only a few by lions and hyenas. Lynx kits die mostly of hunger and disease, and grown lynx mostly at people's hands, with wolves
killing few (from memory, not checked).

## Change

- `INTRAGUILD_KILL_YOUNG` 0.1 → 0.03 and `INTRAGUILD_KILL` 0.01 → 0.004.
- Where people are one side of the meeting, the old 0.01 stays (`PEOPLE_KILL`): people are not tuned.

## Check (ig1221, kata)

The check ran ten years from year 30 on w1218-1 and w1218-2 (r0), with nets day1220-kept-last. The base is claude/cover-guard
bdc87c71; the tuned build is e9433948.

Heads on the whole map at year 10 (base → tuned):

| | w1218-1 | w1218-2 |
|---|---|---|
| lynx | 2,822 → 4,928 | 2,699 → 5,614 (still rising) |
| wolf | 22,812 → 27,042 | 25,598 → 32,520 |
| roe deer | 5.14 M → 4.74 M | 7.06 M → 6.40 M |
| leopard | 8,734 → 8,310 | 15,317 → 14,438 |
| cheetah | 9,995 → 9,605 | 8,627 → 8,430 |
| lion | 3,213 → 3,005 | 5,126 → 4,921 |

Temperate forest, a km² (base → tuned):

| | w1218-1 | w1218-2 |
|---|---|---|
| lynx | 0.006 → 0.011 | 0.006 → 0.013 |
| wolf | 0.031 → 0.040 | 0.034 → 0.047 |
| roe deer | 13.3 → 12.3 | 20.5 → 18.5 |
| deer | 2.09 → 1.98 | 2.83 → 2.63 |
| leopard | 0.021 → 0.020 | 0.036 → 0.034 |

Share of each kind's deaths that are kills in meetings, base → tuned (w1218-1 / w1218-2):

| | w1218-1 | w1218-2 |
|---|---|---|
| lynx | 35% → 16% | 42% → 23% |
| wolf | 24% → 12% | 31% → 16% |
| leopard | 15% → 8% | 15% → 9% |
| striped hyena | 14% → 8% | 20% → 11% |
| cheetah | 7% → 4% | 11% → 6% |

The forest lynx is now inside its field range of 0.005–0.05 a km², and the wolves gain about a third in the forest. Roe come down
8–10%, but they are still far above the record's 1–5 a km². People's losses to beasts are the same in both arms.
