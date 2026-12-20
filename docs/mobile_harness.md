# The mobile harness

How DAEX turns a question into an answer or an action on the phone, and why it is built this way.
Measured in December 2026 on a Galaxy S26 Ultra (SM-S948U) with Gemma 4 E2B on the NPU, LiteRT-LM 0.20.1.

## One turn

1. `ChatViewModel.prepareTurn` gathers the conversation, memory, document excerpts and summary. If the
   conversation no longer fits, `ContextWindow` replaces its older turns with an extractive summary.
2. `DaexServiceImpl` writes the instructions (`assistantInstructions`), adds the tools that are switched on,
   and drops the oldest messages if the total is still over the budget.
3. The model answers, or calls a tool. DAEX runs the tool itself (`PhoneToolRunner`).
4. A tool that **acted** returns a `reply`: that is what the user reads, and the turn ends. A tool that
   **found something out** returns text for the model, which then answers.
5. With thinking on, a first pass without thinking sees whether the model wants a tool; only if it starts to
   answer instead does it think.

The desktop engine (`RemoteDaexService`) uses the same tools, instructions and context blocks.

## What the numbers say

| Finding | Measured | So |
| --- | --- | --- |
| The window is 4,096 tokens, and going over is an error | `Input token ids are too long` | Everything is budgeted to 2,816, leaving room for the reply |
| Reading is fast: about 8,000 tokens/s; writing is 45 tokens/s | 900 tokens of prompt is 0.1 s | Prompt length costs room and accuracy, not time. Don't have the model write what code can |
| Specific tools beat one generic "run an intent" tool | right tool 66/66 against 21/71 | One tool per job, described in a few words |
| More tools make it act when nobody asked | no tool in plain conversation: 22/24 with 14 tools, 10/24 with 30 (an easier set of questions than below) | 14 tools. Measure before adding a fifteenth |
| Picking tools by embedding first doesn't work | the right tool was in the top 4 for 30/69 | No router |
| Thinking makes tool choice worse and slow | 21/24, 7.5 s; without: 24/24, 0.6 s | Act first, think only to answer |
| A tool called `call` never parses | 0/10; `phone_call` 10/10 | Names avoid Gemma's own syntax |
| Constrained decoding | 3.2 s, no better | Off |

Told "no contact found", the model answered "I have drafted a message". So an action that can't start also
answers the user itself (`ToolResult.ask`).

### End to end

97 requests through the whole harness (`HarnessBench`, the three sets once each, no thinking), median 0.6 s to
have acted:

| | Result |
| --- | --- |
| Asked for an action: right tool, right details | 47/49 |
| Plain questions that still used a tool | 7/48; none acted without asking |
| A conversation several times the window | answered, from its newest part |

With the information cards (set `facts`): 14 of 14 questions about distance, places and weather got the right card, and
none of 5 that only sound like it did. Known misses: "tell 213-555-0101 I'll be home by six" offers a call, "how do I
unclog a sink?" lists plumbers, and a text plus directions in one question sometimes gives only the text.
The instructions and descriptions were tuned on the first set and the code
guards on all three, so expect somewhat worse on new phrasings. Repeating a question tells little: the NPU gives
nearly the same answer whatever the seed. Add questions instead.

### What fixed unasked actions

The first version used a tool for 30 of 64 plain answers ("what can I cook with chicken?" opened a map).

- A lower temperature: 27 of 64. No real help.
- Saying "questions, advice, ideas, recipes, writing and maths are yours to answer": 9 of 64.
- The rest in code, since more wording fixed one case and broke another: past chats are only offered for
  questions about the past, messages to "user" or "[name]" are refused, so are alarms and timers when the question
  wasn't about one, and units and "tonight" are worked out in Kotlin.

## Adding a tool

1. Describe it in `ToolRegistry.ALL`: a name, a few words for the model, as few parameters as possible. Ask for
   values the model can copy (a name, `HH:MM`, "90 seconds"), and work the rest out in Kotlin (`ToolTimes`, `Contacts`).
2. Run it in `PhoneToolbox.execute`. Return `ToolResult.confirm` with a card for an
   action (`done` if it is harmless), `ToolResult.ask` when the user has
   to supply something, and plain `ToolResult` for information.
3. Add cases to `HarnessBench`, including plain questions that merely mention the subject, and compare.

## Action cards

The model picks the tool; Kotlin does the rest. `PhoneActions` returns `ToolResult.confirm(ActionCard)`, which ends the
turn. The card is saved with its message, `ActionCardView` draws it, and `CardActions` does what it says once the user
confirms, by tapping or by typing just "yes". The model is not asked again.

- **A card works once.** It is marked as working before anything starts. It expires after an hour, or when a newer card
  of its kind appears. One that was interrupted says so and can't be repeated.
- **It says what happened, not what was meant.** A text is "sent" when the phone's radio reports it sent.
- **Doubt becomes a choice.** Several people, numbers or ride apps are options on the card, not another question.
- **The model reads the outcome later** through `Message.text`: "(Started a call to Mom.)", "(Waiting for the user to
  confirm: ... Not done yet.)". After such a history it still made real calls, 12 of 12, and imitated none of it.
- **Live voice reads the card out and waits for a tap.** A spoken yes isn't accepted: there is no transcript to check,
  and a misheard one would place a call.

### Information cards

Weather, directions and places nearby answer in the chat: `ToolResult.show(card, text)`. The card is in state `SHOWN`,
with nothing to confirm and no expiry. The turn goes on, and the model answers the question in a sentence from `text`.
`InfoCardView` draws the card from `Route`, `Forecast` or `Place` (`CardFacts.kt`). Opening the maps app is optional.

| What | Service | Gets |
|---|---|---|
| Place names, addresses | the phone's `Geocoder` (Google's on most phones) | the name, a wide area around the user |
| "nearest pharmacy", shops by name | photon.komoot.io (OpenStreetMap) | the query, position to about 100 m |
| Routes by car, bike, foot | routing.openstreetmap.de (OSRM) | exact start and destination |
| Weather | open-meteo.com | position to about 1 km |

- None needs a key. Photon and OSRM are free community servers for modest use: at most one route request a second, no
  guarantees, and FOSSGIS advises against hardcoding its address in an app. **Before DAEX has many users, host these or
  pay for a service**; only `Maps.kt` has to change.
- They know no traffic and no public transport. The card says so.
- Without a connection or a position, the card falls back to a button for the maps app.

### Their pictures

Each card has a braille dot picture (`DotArt`), and a route is plotted with its real bends (`RouteArt`, `RouteShape`).

- They move when a card is new or its state changes, for about five seconds, and then rest. Old conversations are still,
  and so is everything when animations are off in Android.
- 12 steps a second, like a terminal. Only the canvas is redrawn.
- The state shows in the dots: they dither in, a line passes over when it is done, some go missing when it failed, and
  they crumble when it was put aside or expired.
- Greys of the scheme's ramp only. Icarus's colour stays his.

`CardGalleryTest` draws the cards on the PC and saves pictures to `app/build/cards`. Don't take screenshots of a phone
for this: they catch whatever else is on it.

SEND_SMS is a permission Google Play only grants to default messaging apps and a few exceptions. For a Play release,
remove it from the manifest: texts then open in the messages app, filled in.

## Running the benchmark

`HarnessBench` asks the model on a connected phone. Nothing is opened, sent or set: the intents are recorded.

```sh
cd DaexAndroid && ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e bench true -e repeats 4 -e class com.daex.android.HarnessBench \
    com.daex.android.test/androidx.test.runner.AndroidJUnitRunner
adb exec-out run-as com.daex.android cat cache/harness_bench.jsonl > bench.jsonl
```

Options: `-e think false`, `-e only '<regex of questions>'`, `-e temp 0.2`, `-e custom '<instructions>'`,
`-e backend GPU`,
`-e set heldout` or `heldout2`. Results are added to the file, so delete it between runs. Let the phone cool below 37 °C first.

**Don't use `connectedAndroidTest`:** Gradle uninstalls the app afterwards, with its models and conversations.
