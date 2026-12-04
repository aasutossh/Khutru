# Khutru UI guidelines

Style A, "soft and rounded": white cards on a light warm-grey page, large rounded corners, DM Sans, one accent
colour (indigo by default). The design reference is the canvas "Khutru redesign — Cashew-style UI proposals",
page 2.

The aim is that someone opening Khutru for the first time understands each screen at a glance and is never asked
more than they need to answer.

## Building blocks (`ui/components/Kit.kt`, `Donut.kt`)

Build screens from these. Do not hand-roll look-alikes.

| Block | Use |
|---|---|
| `KPage` | Every full screen. Big title (+ optional one-line subtitle), back arrow, actions, bottom bar, FAB. |
| `KCard`, `KCardTitle` | Groups of related content: white, 24 dp corners. A card has one subject. |
| `KSectionLabel` | Small capital label above a group of cards ("SETTINGS"). |
| `KNavRow` | A row that opens another screen (chevron). |
| `KToggleRow` | A setting that is on or off. The whole row toggles. |
| `KField` | Text and amount input, with an optional one-line hint. |
| `KChoiceChips` | One choice out of a few (2–6) options. |
| `KMoreOptions` | Optional settings of a form, folded. Its closed state lists what is set inside. |
| `KBottomAction` | The page's main action (Save, Add…), pinned at the bottom. |
| `KPromptSheet` (`PromptSheet.kt`) | A guided setup (salary, new loan, sync): the normal page stays behind and one question at a time pops up in front as a bottom sheet — headline question, its 1–3 inputs, one wide button named after the next question ("Choose account"; the last names the final action), a quiet "Skip" for optional ones. No step counter, ✕ or Back inside. Answers go straight into the page, so a tap outside or Back closes the prompt and keeps them. |
| `LabeledDonut` | Share charts: each slice named with its %, no legend needed. |
| `KDivider` | Between rows inside one card. |

## Rules

1. **One job per screen.** The title says what the screen is for; the main action is one wide button
   (`KBottomAction`) or the FAB. Secondary actions go in the top-right menu.
2. **Ask only what is required.** A form shows its required fields first, usually 1–3. Everything optional goes in
   `KMoreOptions`, which opens by itself when editing something that already uses an option. Defaults should be
   sensible enough that most people never open it.
3. **Plain words.** Say "Bills & subscriptions", not "Recurring rules"; "When the SMS says…", not "Match pattern".
   One short line of help under a field, only when it helps.
4. **Show, don't list.** Charts carry their labels and % (`LabeledDonut`); numbers are rounded on summaries
   (Rs 66,206; Rs 1.2L for big totals) and exact in lists and forms.
5. **Group by meaning,** with cards. Not more than about 6 rows in one card; split or fold the rest.
6. **Empty states teach.** Say what the screen will show and offer the one action that fills it.
7. **Accessible.** Touch targets ≥ 48 dp; every icon-only button has a description; switches are whole rows
   (`KToggleRow`); colours never carry meaning alone.
8. **Add-ons, not empty fields.** Optional extras of a quick form (note, tag, receipt…) are a row of "+ Note",
   "+ Tag" chips; each part appears when tapped or when it already holds something. Long pick-lists (e.g. a
   budget's categories) show only what is chosen, with a "Choose" button for the full list.
9. **Hide what does not apply.** A Home widget with nothing to show (no budgets, nothing due) draws nothing; a
   checklist shows only the steps left.
10. **Consistent spacing.** Cards: 16 dp side margin, 12 dp apart, 16 dp padding. Page title: `headlineLarge`.
   Card title: `titleMedium`. Help: `bodySmall` in `onSurfaceVariant`.
