# Translation terminology

Hindi subject dictionaries are stored in `terminology/hi/*.json`. Each key is an English source term; each value names the
preferred Hindi school term, alternate Hindi/loanword forms that should be normalized, and an optional subject label.
The source narration must contain the key as a whole word before an alternate translation is changed. This reduces
false substitutions in unrelated sentences.

Add reviewed entries to a subject file, or override/add terms for one lesson in the storyboard materials directory as
`<lesson>_terminology_<language>.json`, for example `Acid-base Indicators_terminology_hi.json`. Entries take effect on
the next Transcribe run. This is a curated consistency glossary, not automatic subject classification: dictionaries are
loaded for the target language and source-term matching decides whether a term applies.

Example:

```json
{
  "virus": {"preferred": "विषाणु", "aliases": ["वायरस"], "subject": "biology"}
}
```

## Status and exact aliases (everyday words of children's videos)
`terminology/<lang>/everyday.json` (hi, ta, te, ml) holds everyday nouns. Each entry may carry `"status"`:

* `approved` - a teacher confirmed the preferred word; this Java pipeline applies it (and the Python refine step enforces it);
* `proposed` - not confirmed yet: this Java pipeline ignores the entry; the multi-language dub (open_edu_video_generator, `app/multi_terms.py`)
  replaces only the listed WRONG words and reports every use for sign-off.

An alias `"wrong=>right"` is replaced exactly (use it for an inflected form); a plain alias is replaced by `preferred`. `source_excludes`
stops the entry when the English line has another word (a "box" is not a "basket"). To confirm a word, change `proposed` to `approved`.
