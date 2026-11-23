# Tisma Scanner: notes for future sessions

State of the work and the owner's decisions are in `PROGRESS.md` (newest first). Read it before starting.

## Language

- Code, comments, documentation inside the code and commit messages: **English**.
- What the app shows to people, and the replies to the owner: Spanish (tú).

## Code style: Marlin style

The owner's rule for every TISMA project (2026-11-23): code is written and documented "the Marlin way", in as
much detail as anyone needs to understand it by reading it. It applies from now on, to new code and to everything
touched; existing code does not have to be rewritten at once. In this repository it is written in English (owner,
2026-11-23).

1. **A header in every file**: what it is, what it is for, how it fits with the rest, units and conventions, and
   an example of use.
2. **Sections with big separators**, as in Marlin: a line of `=====` with the section's name, and subsections
   `--- name ---`.
3. **Every configuration parameter explained where it is defined**, as in Marlin's `Configuration.h`: what it
   does, its unit, a sensible range, the default, and what happens if it is pushed too far.
4. **Every function and class documented**: what it does, its parameters with units, what it returns, its errors
   and, when it is not obvious, why it is done that way.
5. **Inline comments for what is not evident** (formulas explained, performance shortcuts, compatibility,
   security); nothing obvious is commented.
6. **Descriptive names**, no cryptic abbreviations.

Illustrative example of the form (the constant is made up; Kotlin here, Python the same with `#` and docstrings):

```kotlin
// =====================================================================================================
// Motion blur
// =====================================================================================================

// --- Limits ---

/**
 * Largest motion blur that is still corrected on the phone, in pixels of the full photo.
 * Range 20-80; default 40. Higher values let through photos whose deconvolution rings (halos at edges).
 */
const val MAX_DEBLUR_PX = 40.0
```
