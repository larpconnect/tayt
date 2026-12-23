# Tayt FAQ

Anticipated or actual Frequently Asked Questions. Also questions I've asked myself.

## Why the two names?

Habit. I learned a long time ago to create separate _publish_ names from _project_ names. Because if the publish name changes (and it frequently does) then you don't have a bunch of code references pointing to `<old-name>` that you then have to clean up. You can theoretically start with them the same and then diverge them later, but then you **will** get bug reports from people saying that you are "still using the old name" in a document you hadn't looked at in 3 years that really is referencing the project name but the reporter didn't realize that **and** it makes the initial refactor much, much harder. 

So instead I'm going with a two-tiered approach:

- `tayt` (named after [a goddess of textiles](https://en.wikipedia.org/wiki/Tayt)) is the **project** name
- `skein` (named after [a unit of twine or yarn](https://en.wikipedia.org/wiki/Hank_(unit_of_measure)) is the **publish** name

Eventually I may synchronize them so that they are both `skein` or some variant on that, but that decision will happen closer to a 1.0 release.

I may eventually regret this, but it's a pattern that has served me well on multiple projects and so I do it out of habit nowadays.

## Why Isn't It Federated

I want it to be, but after doing the analysis on that on another project of mine I determined that increases the difficulty by about an order of magnitude, and I'd rather have working software than non-working software. 

Still, I want to revisit this in 2.x (either for 2.x or for a 3.0 release).
