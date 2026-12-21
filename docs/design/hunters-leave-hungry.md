# Hungry resident hunters leave sooner

2026-12-21, branch `claude/lynx-trace`.

## Why

With forest roe cut to 0.15 of their numbers, the roe stayed near 2 a km² for five years (cut1221). The lynx fell to a quarter, though, so that state could not hold. The traces:

- **Finding roe was not the limit** (lt1221). Even at roe ×0.15 a lynx came on 2.5–4.5 roe a party-day of searching, its search image 0.92–0.98. Each kill took 4.3 days, almost all of it eating. So its kills, about 25 roe a year, are set by its need.
- **The lynx starve where the roe are gone** (lm1221). 98–99% of the lynx's hunger deaths fell where roe were under 0.5 a km², in cut and uncut worlds alike. Where roe were over 1 a km², lynx were fed 1.00 and none starved.
- **They stayed there** (lv1221). At each move, 10–14% of the lynx left a roe-less hex, against 4–10% where roe were plenty. A resident hunter leaves by `SPILL_HUNGER × (1 − fed)` for this week alone. Their burnt body stood at 39–70 days against the 11 that kill them, because a beast of prey's count had no ceiling.
- **The deaths fall on a few** (sh1221). On roe-less ground 80–90% of the lynx's time was fully fed, on other game and small prey. 92–99% of the hunger deaths there fell on the tenth fed 0.25–0.75. At `SPILL_HUNGER` 0.1 those lynx left at 2.5–7.5% a week and starved first.

## The change

1. **A beast of prey's burnt body stands no higher than where all have died of it** (`Hazards.spentAfter`), as the plant-eaters' has since 2026-12-08. People are left as they were. Unbounded, arrivals mixed into a place past that point inherited it, and the place stopped dying of hunger at all.
2. **A resident hunter's need to leave counts the body it has burnt**, against what kills it (`spillHunters`): need = max(1 − fed, burnt / starve days, thirst, …). Alone this changed nothing measurable (st1221): with the cap, the burnt body on roe-less ground averages 0.4–2 days. It is kept because a hunter that has burnt most of its body should leave as one getting little food does.
3. **`SPILL_HUNGER` 0.1 → 0.4**: a hunter fed a half leaves at a fifth a week. This is a parameter tune.

## The check

sp1221: 10 years from year 30 on w1218-1 and w1218-2 (replicate 0), against ig1221's tuned arm. st1221 has changes 1 and 2 only. Heads on the map at year 40:

| | ig1221 w1 | st1221 w1 | sp1221 w1 | ig1221 w2 | st1221 w2 | sp1221 w2 |
|---|---|---|---|---|---|---|
| Lynx | 5,076 | 6,266 | 7,457 | 5,776 | 6,266 | 6,682 |
| Leopard | 8,461 | 11,318 | 11,172 | 14,952 | 16,077 | 15,093 |
| Wolf | 27,963 | 26,404 | 27,694 | 34,419 | 36,301 | 36,782 |
| Cheetah | 9,970 | 4,655 | 3,576 | 8,841 | 4,245 | 3,013 |
| Lion | 3,064 | 2,822 | 2,584 | 5,018 | 4,838 | 4,383 |
| Striped hyena | 45,276 | 47,481 | 43,866 | 46,025 | 46,588 | 40,400 |
| Roe deer | 4.74 M | 5.13 M | 4.76 M | 6.40 M | 6.59 M | 5.70 M |
| Wild boar | 1.45 M | 1.49 M | 1.49 M | 2.13 M | 2.13 M | 1.94 M |

- **The cheetah halves with the cap.** It leaves the forest and the woods, where it lived hungry: before, 22% of cheetahs were in temperate forest at fed 0.79 (w1). Now cheetahs are 0.000–0.001 a km² in forest and fed 0.98. In steppe they stand at 0.010–0.018 a km² (field 0.001–0.02), against 0.022–0.041 before.
- **The lynx spread to the dry country,** where it stands in for the caracal. In steppe it goes 0.002–0.005 → 0.007–0.008 a km², in shrubland 0.003–0.005 → 0.009–0.010. In temperate forest it is 0.013–0.014 (field 0.005–0.05).
- **Forest roe:** 11.9 a km² (w1), and 11% fewer on the map in w2.

Single replicates, one world each. The low-roe state is still not held: with roe cut, lynx still fall by about half in three years (sh1221). What else holds them down is open.
