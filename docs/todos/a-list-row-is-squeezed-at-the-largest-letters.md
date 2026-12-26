---
title: A list row is squeezed at the largest letters
kind: todo
status: open
priority: low
area: ui
updated: 2026-12-26
---

# A list row is squeezed at the largest letters

On a screen 320 dp wide with the letters at twice their size, a row keeps its picture beside the words, and about 96 dp are left for them.
A word wider than that breaks inside itself, and one that cannot be hyphenated breaks without a hyphen.

| Where | What it shows | Picture of the test |
|---|---|---|
| the badge that says where a place comes from | "Re / ached 40:12 on Sound- / bar" | `place-row-large` |
| the follow mark | "un- / known" | `place-row-large` |
| a title in a queue group | "The Cloc / kmaker's Garden" | `kept-up-next-group-large-letters` |
| why a picture stopped | "be- / cause", "connec- / tion" | `the-sound-is-here-the-picture-stopped-largest-letters` |

Two more break only with a hyphen, which is how the theme wraps a long word, and have all the width there is: "The Light- / house" on a Carry on card
(`carry-on-phone-dark-largest-letters`) and "GO → Lo- / quax: Man- / darin" on the break screen (`takeover-largest-letters`).

**What would cure the rows:** the picture above the words, or a smaller picture, once the letters are large. That changes how every list looks for
somebody with large letters, so it is a choice to make first. The tab names were cured another way, because each is one short word in a fixed place
(`rememberOneSizeForAll`, [visual language](../features/visual-language.md)).
