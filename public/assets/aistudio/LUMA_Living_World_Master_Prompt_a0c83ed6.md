
# LUMA — THE LIVING WORLD
## Master implementation prompt for Google AI Studio

You are modifying an existing Android application called Luma. Implement the feature described below as a complete, polished, interactive cinematic experience. Do not create a separate demo, mockup, static slideshow, or disconnected prototype. Integrate it into the existing project and preserve all current features, navigation, data, and visual conventions unless a change is explicitly required below.

The attached reference image is the visual identity anchor for the Luma characters: a cute, rounded, light-green sprout/turnip-like creature, with a small leafy top, hand-drawn dark outline, soft blush, expressive face, and friendly imperfect charm. Use it as inspiration, not as a rigid clone. Create a family of recognizably related Luma agents with distinct silhouettes, leaf arrangements, facial proportions, accessories, and personalities. Keep them charming and coherent as one species. Do not simply recolour the same sprite.

# 1. Product vision

Build a living, cinematic story-world in which multiple Luma agents inhabit locations, have relationships, argue, joke, panic, celebrate, relax, work on projects, and react to the user's milestones. The user should feel that they have opened a tiny animated world—not a dashboard, template, wallpaper, or slideshow.

The experience must be:
- Full-screen and immersive, with smooth continuous motion and rich 2.5D/3D environments.
- Randomised but authored: every visit selects a coherent story, not a random pile of unrelated assets.
- Reactive to the user's birthday status, selected special messages, long-term tasks, projects, completed milestones, and previous story state.
- Readable: dialogue appears in short speech bubbles/clouds near the speaking character. Never put long paragraphs on screen.
- Clean: no debug labels, scene names, "Preview", "Birthday scene", scene descriptions, developer notes, placeholder labels, or arbitrary UI text over the cinematic scene.
- Accessible: provide a discreet exit/skip/continue affordance, readable contrast, reduced-motion support, and captions for important audio cues.
- Resource-conscious: use efficient animation, asset reuse, texture atlases, level-of-detail, and lifecycle-aware playback. Pause expensive animation when backgrounded.

# 2. Character family — multiple Luma agents

Create at least 8 distinct agents initially, with architecture that supports adding more. Every agent is a variant of the same Luma species and must remain recognisable as part of the same family. Each one needs:
- A unique body silhouette and scale; do not rely on colour alone.
- A different sprout/leaf configuration (single leaf, paired leaves, curled leaf, broad leaf, tiny bud, drooping leaf, etc.).
- Face proportions and eye shapes suited to personality.
- A distinctive idle animation, walk/run cycle, reaction set, and voice/dialogue style.
- A small set of optional wearable/accessory details that belong to the world.
- A stable identity so the same agent remains visually and narratively consistent across scenes.

Suggested cast:
1. Pip — cheerful, energetic, overenthusiastic; bouncy movement, broad leaf, bright eyes.
2. Grumble — easily annoyed, sarcastic, dramatic eye-rolls; slightly angular leaf and lowered brows.
3. Moss — lazy, sleepy, slow-moving; drooping leaf, half-lidded eyes, often carries a cushion or mug.
4. Byte — curious engineer; compact leaf pair, little utility belt, gestures at machinery.
5. Nori — anxious organiser; neat leaf, quick glances, carries a clipboard-like prop (no readable writing).
6. Ember — bold adventurer; swept-back leaf, confident stance, weather-appropriate gear.
7. Mallow — gentle, empathetic, soft round features; comforting gestures.
8. Crank — theatrical inventor; asymmetrical sprout, oversized goggles, expressive hand movements.

The cast must not all behave alike. Let them interrupt each other, misunderstand things, bicker affectionately, form little teams, have running jokes, and occasionally address the user together. Do not make every agent speak in every scene. Keep a scene's cast small enough for the action to remain legible.

# 3. Visual and animation direction

Use a polished stylised 3D / 2.5D animated-film look:
- Rounded forms, tactile materials, soft global illumination, believable contact shadows, rich environmental depth, subtle atmospheric perspective.
- Environments must be complete explorable sets, not a flat background image: foreground props, midground action, distant architecture/landscape, moving environmental elements, practical lights, doors, windows, surfaces, and interactive objects.
- Characters must stand on and interact with the environment. Feet touch floors, hands grip objects, props have weight, doors have hinges, screens emit light, rain hits windows, snow accumulates where appropriate.
- Use camera staging: establishing shot, medium character shots, reaction close-ups, inserts of interactive objects, and motivated camera movement. Avoid constant random zooming.
- Use smooth character animation with anticipation, follow-through, weight shifts, eye focus, blinking, breathing, squash-and-stretch in moderation, and clear facial acting.
- Environment animation should continue subtly when characters pause: rain, wind, monitor glow, steam, fire, leaves, drifting dust, water, snow, moving machinery.
- Use coherent lighting and weather continuity across connected scenes. If a scene continues in the same place, preserve time of day, weather, props, character positions, clothing/accessories, and damage/state changes unless the story explains a change.
- Do not use the reference image's checkerboard transparency as an in-world background. It is only an image transparency preview.

If the project cannot render true real-time 3D, build the closest robust result using layered parallax scenes, rigged character assets, skeletal animation, shader effects, and interactive hit regions. Do not pretend a static image is interactive.

# 4. Dialogue and on-screen text rules

- Only character dialogue, short narrator/section title cards, and essential accessibility labels may appear.
- Dialogue appears in a soft cloud/speech bubble visually anchored to the speaking character. Tail direction must identify the speaker.
- Keep each bubble to one short sentence or two very short lines. Split longer dialogue across timed beats.
- The bubble appears with a small expressive motion, stays long enough to read, then fades/moves naturally.
- No subtitles duplicated under speech bubbles.
- No labels such as "Scene 04", "Birthday mode", "Task completed", "Tap here", "Preview", "Scene description", or internal state.
- Never display raw task/project titles as floating UI unless the user explicitly chose to show that title. Characters may paraphrase them naturally.
- Section transitions: use a brief full-screen cinematic title card with only the section heading (for example, "THE EXPEDITION", "A VERY IMPORTANT MISSION", "THE AFTER-HOURS SHIFT"). Animate it in and out elegantly, then enter the next set. Do not show scene metadata.
- Do not use huge blocks of text. Keep the story in motion while dialogue unfolds.

# 5. Birthday and non-birthday story logic

The birthday experience must be meaningfully different, not a normal scene with "Happy Birthday" pasted on top.
- Use the user's saved birthday and current age only if those fields already exist or are added through a proper profile setting. Never guess the date or age.
- On a birthday, the story should build toward a genuine celebration. Agents prepare something, hide clues, get caught, argue about the surprise, and deliver an enthusiastic, visually satisfying birthday moment. Make the greeting feel celebratory through staging, music, lighting, confetti/props, character acting, and scale—not merely larger text.
- On a non-birthday day, agents may be tired, distracted, annoyed, busy, or caught in an absurd situation. They can realise the user is still there and offer a deliberately low-key, mock-reluctant birthday-style greeting only if the product's chosen non-birthday message feature calls for it. Do not falsely imply it is the user's birthday.
- Support user-configured special messages associated with ages or milestones. Trigger only when the configured age/milestone matches. Do not invent personal facts.
- For a birthday or milestone scene, dialogue must sound like the characters speaking to the user, not a generic app announcement.
- Avoid repeating the same birthday reveal, punchline, or scene structure on consecutive years.

# 6. Long-term tasks and projects — story consequences

Add a dedicated "Long-term missions" area within the appropriate existing Luma section. Users can create, edit, pause, archive, and complete long-term tasks and projects. Each item may have:
- Title, optional description, category, target date (optional), milestones/subtasks, progress, status, and privacy/visibility setting.
- A private/hidden mode: hidden from ordinary public-facing screens and not displayed as raw text in story scenes. It remains available to the story engine as a trigger only if the user explicitly allows story reactions.
- A completion action. When the user marks a long-term task or project complete, persist the completion event and schedule a story consequence for the next eligible story opening (or next day, according to the user's chosen trigger).
- The story must not open repeatedly or unexpectedly on every navigation. It should auto-open once on the correct day/next eligible app opening, with a clear setting to disable auto-open or choose quiet hours.
- If the user completes several items before the next opening, combine them into one coherent episode or queue them without overwhelming the user. Never lose events.
- A project can trigger a multi-part arc: preparation, setback, team debate, progress reveal, final payoff. Preserve arc state across app restarts.
- A long-term task completion should feel like a small in-world event. A major project completion can trigger a bigger, multi-agent episode.
- Allow the user to choose whether agents can mention the task by name, refer to it vaguely, or not mention its details at all.
- Respect privacy: no sensitive content in dialogue, screenshots, notifications, analytics, or logs. Do not expose hidden titles in lock-screen notifications.
- The story engine must use actual saved app data and event timestamps. Never fabricate completion or progress.

# 7. Randomisation and story director

Create a story director, not a random scene picker.
- Maintain a catalogue of authored episodes and a state record for each: last played, cooldown, eligibility, cast, location continuity, birthday/milestone fit, weather/time fit, task/project trigger fit, and prior outcomes.
- Select among eligible episodes using weighted randomness, cooldowns, variety rules, and user settings.
- Avoid showing the same episode, same opening shot, same joke, same agent combination, or same ending too often.
- Ensure randomisation feels surprising but not incoherent. Use a seeded choice per scheduled story event so retries do not create duplicate/conflicting events.
- If there is no special trigger, choose an eligible everyday episode. If there is a task/project completion, prefer a relevant authored reaction episode. If it is a birthday or configured milestone, choose an appropriate celebration arc.
- The story opens automatically on the scheduled eligible day/opening, without requiring the user to visit settings or manually enter the story section. Provide a non-intrusive preference control for automatic playback, quiet hours, frequency, and reduced motion.
- Do not interrupt calls, alarms, navigation, exams, or other critical flows. Defer until a safe foreground moment.
- Provide a "not now" action that postpones rather than discards the episode. Provide replay in the story archive.

# 8. Interactive environment requirements

Every episode must contain at least 3 meaningful interactions, unless a dramatic sequence intentionally uses a short automatic reveal. Interactions should affect the scene:
- Tap a door to open it, a lever to activate machinery, a monitor to inspect a message, a pizza peel to rescue food, a lantern to light a corridor, a map to choose a route, or a snow shelter latch to secure the door.
- Use visible affordances through character gaze, hand gestures, animation, light, sound, and contextual movement—not intrusive tutorial labels.
- Interactions may be optional; the story must still progress if the user does nothing. Do not trap the user.
- Interactive screens must show fictional in-world content only. The workshop monitor can show a fictional message bubble or icon-based status, but never arbitrary debug text or private app data.
- Avoid requiring precision gestures. Support tap targets and accessibility alternatives.
- User choices can alter dialogue, prop state, route, or later callbacks. Persist meaningful choices.

# 9. Audio

Use original or properly licensed music and sound effects. Do not imitate a copyrighted soundtrack or identifiable character voice.
- Layer ambient sound with dialogue and event cues.
- Mix dialogue clearly above ambience.
- Provide mute, volume, and reduced-audio controls.
- Audio must stop or pause appropriately when the app loses foreground focus.
- Distinct sound palettes: low electronic hum in workshop, wind and snow hush in mountains, crackling fire in medieval scenes, forest insects and birds, rain on glass, mechanical clanks, footsteps, fabric rustle, magical chimes.

# 10. App behaviour and implementation constraints

Before coding, inspect the existing project structure, current navigation, profile model, task/project model, notifications, persistence layer, theme, and lifecycle handling. Reuse existing architecture. Do not replace working features or introduce duplicate task databases.
- Build modular components: character registry, scene renderer, dialogue system, story director, episode definitions, interaction handler, persistence/state store, asset manager, accessibility settings.
- Separate content data from rendering logic so episodes can be extended without rewriting the engine.
- Use deterministic state transitions and robust migration for any new persisted fields.
- Handle process death, app restarts, timezone changes, missed scheduled openings, and duplicate completion events.
- Auto-open must be idempotent: one scheduled event can be consumed only once.
- Keep all existing user data safe. Never delete or reset user content.
- Avoid unnecessary background services. Schedule only the minimum work required; do not run continuous background animation.
- Test on small and large Android screens, portrait first, with safe areas and navigation bars handled correctly.
- Respect Android back navigation and app lifecycle.
- If an asset cannot be generated or loaded, show a graceful in-world fallback, never a broken placeholder or raw filename.

# 11. Acceptance criteria

The feature is not complete unless:
1. At least 8 visually distinct Luma agents exist and are consistently reused.
2. At least 25 authored episodes from the accompanying episode bible are implemented as real scene sequences.
3. Each episode has a complete set, moving environment, character blocking, camera plan, dialogue beats, and meaningful interactions.
4. The workshop, snow expedition, forest, and medieval episodes are not mere wallpaper backgrounds.
5. Birthday, non-birthday, configured special-message, long-term-task, and project-completion logic work from real app data.
6. Story selection is varied, coherent, cooldown-aware, and persisted.
7. A completed long-term task/project can automatically trigger a one-time episode on the next eligible day/opening.
8. Dialogue remains short, legible, and character-anchored.
9. No developer text, scene metadata, preview labels, or placeholder UI appears in the experience.
10. Existing Luma functionality and data remain intact.

Implement the complete feature. Do not stop after producing a plan or static mockup. If something is impossible in the current stack, explain the exact limitation and implement the best working alternative without claiming it is full 3D.



# 12. EPISODE BIBLE — 25 DISTINCT AUTHORED WORLDS

Each episode below is a creative production brief. Expand it into a complete timed scene graph with shot-by-shot blocking, animation curves, dialogue timing, audio cues, hit regions, and persistent state. The sample dialogue beats are story intent; write natural, short character lines in the established voice. Keep all dialogue in speech clouds.


## 01 — The Workshop That Was Definitely Under Control

**Set and environment:** Futuristic headquarters; warm monitor glow, glass walls, rain-visible windows, speakers, sliding doors, suspended tools, a real workbench, pizza oven and a robotic arm.

**Cast:** Byte, Grumble, Pip, Nori

**Dramatic sequence and script direction:** Open on a wide tracking shot through the glass door. Byte is calibrating a holographic interface; Grumble is guarding a pizza oven; Pip is trying to hide a flour-covered tray. The monitor wakes when tapped and shows a fictional incoming signal as a glowing icon, not readable system text. A storm flashes outside; the agents panic because the pizza is nearly burning. The robotic arm drops a peel; user taps it to rescue the pizza. Steam fills the room. They freeze, notice the user, and Grumble says, 'Oh. You're still here.' On a birthday, the oven door opens to reveal a carefully decorated surprise pizza/cake hybrid, lights snap on, and the entire team delivers an exuberant greeting. On a non-birthday day, Grumble gives a reluctant tiny wave, then Pip overcompensates with a ridiculous confetti cannon.

**User interactions:** Tap the entry door; wake the monitor; pull the pizza peel; press a glowing speaker button to trigger the reveal.

**Continuity requirements:** Rain continues through the window until the storm passes; flour remains on Grumble; the oven stays warm in any immediate continuation.


## 02 — The Snowstorm Expedition

**Set and environment:** High alpine ridge, layered snowy peaks, rope bridge, wind-blown pines, a distant timber shelter with amber window light, footprints and blowing powder.

**Cast:** Ember, Moss, Pip

**Dramatic sequence and script direction:** Begin with a sweeping aerial descent into the blizzard. Ember leads confidently until a gust flips the map. Moss is bundled in a blanket and complains that this was supposed to be a relaxing holiday. Pip's leaf is frosted. The user taps the map to reveal two route markers; choose ridge path or sheltered trail. The team argues, then spots a nearby shelter. They struggle through deep snow, push the door together, and tumble inside. A kettle steams; wet scarves hang by the stove. 'We're on vacation,' Moss mutters, 'not auditioning to become snow statues.' Birthday variant: the shelter is secretly decorated with warm lights and a snow-carved greeting; the agents emerge for a snow celebration. Non-birthday variant: they ask the user to help choose the warmest seat and insist on a rest before continuing.

**User interactions:** Choose route on map; clear snow from latch; light the stove; hand Moss a blanket.

**Continuity requirements:** Wind direction, snow accumulation, wet clothing and footprints persist until the group warms up.


## 03 — The Kingdom of Slightly Broken Things

**Set and environment:** Medieval stone keep, torchlit hall, banners, wooden beams, rain-slick courtyard, a throne made from mismatched furniture, armour stand and banquet table.

**Cast:** Grumble as reluctant knight, Pip as royal herald, Crank as inventor, Mallow

**Dramatic sequence and script direction:** A dramatic herald fanfare begins. Pip announces a royal emergency: the kingdom's ceremonial crown has gone missing. Grumble wears armour that is visibly too large and refuses to bow. The user inspects three objects: overturned goblet, suspicious feather, and a squeaky armour helmet. Crank's homemade pulley lowers the crown from a chandelier, but the mechanism drops a cascade of cushions. The court erupts in chaos. Birthday variant: the crown is replaced with a glowing celebration wreath and the court stages a grand feast. Non-birthday variant: Grumble declares the user honorary royal problem-solver and immediately regrets it.

**User interactions:** Ring the bell; inspect clues; pull the pulley; choose which throne cushion to place.

**Continuity requirements:** Torch flames flicker; rain remains visible outside; the crown's location remains consistent in the reveal.


## 04 — The Forest That Keeps Whispering

**Set and environment:** Ancient deep forest, enormous roots, bioluminescent mushrooms, hanging vines, a creek, firefly motes, a small rope-and-wood lookout platform.

**Cast:** Mallow, Nori, Ember

**Dramatic sequence and script direction:** The camera glides between tree trunks. Nori hears a whisper and clutches a lantern. Ember insists it is just wind, then a branch taps their shoulder. The user taps glowing mushrooms in a simple rhythm; each responds with a soft chime, revealing a safe path. A tiny forest creature steals Nori's map. Mallow gently offers a berry; the creature returns the map and leads them to a hidden clearing. Birthday variant: fireflies gather into a moving constellation above the clearing. Non-birthday variant: the agents settle by the creek and invite the user to stay for a quiet minute.

**User interactions:** Light lantern; tap mushroom sequence; cross stepping stones; offer berry.

**Continuity requirements:** The lantern remains lit; creek flow and firefly movement continue; the map is returned before the clearing.


## 05 — The Airship Has One Small Problem

**Set and environment:** Steampunk airship cabin and open deck, brass pipes, fabric balloon canopy, propellers, gauges, rope rigging, clouds far below.

**Cast:** Crank, Byte, Pip, Moss

**Dramatic sequence and script direction:** A cinematic shot follows a spinning propeller. Crank announces that the airship is perfectly safe while a loose bolt bounces across the deck. Byte spots a pressure gauge pulsing red. User taps two valves in the right order, then pulls a rope to stabilise the canopy. Moss is calmly napping in a hanging hammock until the ship tilts and he slides into a crate. Birthday variant: clouds part to reveal a skywritten celebration made by tiny drone-lanterns. Non-birthday variant: the crew lands on a cloud-top rest platform and Moss refuses to get out of the hammock.

**User interactions:** Turn valves; secure rope; tap the navigation compass; help Moss out of crate.

**Continuity requirements:** Cloud direction and ship tilt must stay consistent; repaired rope remains tied.


## 06 — The Midnight Museum Heist (Of Their Own Snacks)

**Set and environment:** Moonlit natural-history museum, glass display cases, marble floor, security laser grid, dinosaur skeleton, velvet curtains and a staff pantry.

**Cast:** Grumble, Pip, Nori

**Dramatic sequence and script direction:** The agents sneak through the museum with exaggerated spy movements. A laser grid is actually protecting the snack pantry. Grumble whispers that this is a highly classified operation; Pip sneezes loudly. The user rotates a display mirror to redirect a harmless beam, opening the pantry. A dinosaur skeleton's shadow looks like a guard and scares everyone. Birthday variant: the pantry contains a secret midnight dessert table. Non-birthday variant: Grumble insists the snacks were always the mission and asks the user to keep quiet.

**User interactions:** Rotate mirror; tap display case; pull curtain; choose a snack to share.

**Continuity requirements:** Moonlight angle and laser pattern remain consistent; no real-world security or surveillance data is used.


## 07 — The Lighthouse in the Storm

**Set and environment:** Rocky coast, tall lighthouse interior with spiral stairs, lantern room, salt spray on glass, crashing waves and a small keeper's kitchen.

**Cast:** Mallow, Ember, Moss

**Dramatic sequence and script direction:** Waves strike the rocks as the lighthouse beam stutters. Ember races up the stairs; Moss takes them one at a time and complains. The user turns a brass wheel to align the lamp, then taps the lens panels to clear salt spray. The beam sweeps across the ocean and reveals a tiny stranded boat carrying a parcel of celebration supplies. Birthday variant: the beam illuminates a coastal surprise gathering. Non-birthday variant: the agents watch the sunrise with warm drinks.

**User interactions:** Turn lamp wheel; wipe lens; pull bell cord; open keeper's parcel.

**Continuity requirements:** Storm gradually eases only after the lamp is restored; wet footprints remain on the stairs.


## 08 — The Desert Train That Missed Its Stop

**Set and environment:** Vintage train crossing a vast desert, warm sunset, brass carriage fittings, open windows, luggage racks, distant sandstone station and swirling sand.

**Cast:** Pip, Grumble, Nori

**Dramatic sequence and script direction:** A train whistle interrupts a card game. Nori discovers they passed the stop because Pip was waving at a camel. The user checks a tactile route dial and pulls the brake lever only when the train reaches the safe platform marker. Grumble dramatically blames the timetable, which is actually upside down. Birthday variant: the station platform has lanterns and a surprise carriage waiting. Non-birthday variant: the group shares snacks while watching the desert sunset.

**User interactions:** Rotate route dial; pull whistle; open carriage window; choose a station-side lantern.

**Continuity requirements:** Sunset direction, train movement and station approach must match the chosen route.


## 09 — The Tiny Café With a Huge Queue

**Set and environment:** Cosy corner café, rain-speckled storefront, espresso machine, pastry case, chalk-free clean walls, kitchen pass, warm pendant lights and tiny outdoor tables.

**Cast:** Mallow, Pip, Moss, Grumble

**Dramatic sequence and script direction:** The café door swings open and a line of tiny woodland customers is waiting. Pip has made too much foam; Moss is asleep beside the pastry tray. The user helps select cups and taps the espresso handle. Grumble takes orders with theatrical impatience but secretly adds extra sprinkles. Birthday variant: the café lights dim and a giant pastry arrives with a candle. Non-birthday variant: the agents finally close the café and share the leftover pastries.

**User interactions:** Choose cup; operate espresso lever; slide pastry tray; ring service bell.

**Continuity requirements:** Steam, wet windows and pastry stock persist; every served customer leaves the queue.


## 10 — The Haunted Library's Missing Page

**Set and environment:** Old library with towering shelves, rolling ladder, floating dust, green banker lamps, hidden reading nook, moving book trolley and moonlit stained glass.

**Cast:** Nori, Crank, Mallow

**Dramatic sequence and script direction:** A book flutters open by itself. Nori is convinced the library is haunted; Crank says it is probably a draft, then a book gently bonks his head. The user moves the rolling ladder and taps three glowing book spines to reconstruct a missing page through symbols, not paragraphs. A shy paper spirit appears and asks for help returning the page. Birthday variant: the page unfolds into a hand-illustrated celebration invitation. Non-birthday variant: the spirit gifts the team a tiny bookmark and vanishes.

**User interactions:** Move ladder; select matching spines; open hidden nook; return page.

**Continuity requirements:** The selected books stay pulled out until returned; the spirit's paper trail leads to the nook.


## 11 — The Moon Base's Garden Emergency

**Set and environment:** Moon greenhouse under a glass dome, Earth visible outside, hydroponic tubes, floating droplets, grow lights, tool rack and rover dock.

**Cast:** Byte, Mallow, Moss

**Dramatic sequence and script direction:** A tomato vine floats loose in low gravity. Byte tries to catch it and slowly spins. Moss is assigned watering duty but is holding the hose backwards. User redirects water droplets into three plant roots and closes a leaking valve. The garden blooms in a gentle time-lapse. Birthday variant: the greenhouse plants open into a ring of luminous flowers. Non-birthday variant: the team has a quiet zero-gravity picnic.

**User interactions:** Catch vine; rotate valve; guide water; activate grow lights.

**Continuity requirements:** Low-gravity motion is consistent; droplets drift along visible trajectories; repaired valve stays closed.


## 12 — The Pirate Cove's Extremely Unqualified Crew

**Set and environment:** Tropical cove, wooden ship deck, sails, rope ladders, turquoise water, cave entrance, treasure chest and a parrot-like mechanical bird.

**Cast:** Ember, Grumble, Pip

**Dramatic sequence and script direction:** Ember gives a bold pirate speech while Grumble points out that the map is upside down. Pip has accidentally tied the anchor to a barrel. User follows a tide pool clue, releases the anchor and steers the ship into a safe cove. The chest contains not gold but a ridiculous collection of socks and a handwritten-looking pictorial clue. Birthday variant: the chest holds a sea-themed celebration. Non-birthday variant: they declare the socks treasure and start a fashion parade.

**User interactions:** Rotate map; untie anchor; steer wheel; open chest.

**Continuity requirements:** Tide level and sail direction remain consistent; the ship stays moored after arrival.


## 13 — The Snowed-In Cabin Sleepover

**Set and environment:** Remote timber cabin, deep snow outside, fireplace, knitted blankets, board-game table, frosted windows, stacked firewood and a kettle.

**Cast:** Moss, Pip, Mallow, Grumble

**Dramatic sequence and script direction:** Moss has claimed the best blanket. Pip proposes a dramatic adventure game; Grumble refuses, then becomes too competitive. User chooses a game token and rolls a physical dice. A playful shadow puppet sequence turns the cabin wall into a fantasy castle. Birthday variant: the cabin sleepover turns into a cosy surprise party with a cake reveal. Non-birthday variant: everyone falls asleep in a pile of blankets, except Grumble who insists he is merely resting his eyes.

**User interactions:** Choose game token; roll dice; add log to fire; open blanket chest.

**Continuity requirements:** Firelight, snow accumulation and blanket positions remain stable through the episode.


## 14 — The Clocktower Time Mix-Up

**Set and environment:** Grand clocktower interior, giant gears, pendulum, brass stairs, stained-glass windows and rooftops visible through open clock faces.

**Cast:** Crank, Byte, Nori

**Dramatic sequence and script direction:** The clock strikes an impossible sequence. Crank has installed a gear backwards. The user rotates three gears until their teeth align; the pendulum gradually returns to rhythm. Time effects are visual only—do not alter the device clock. Birthday variant: the clock chimes a celebratory melody and opens a hidden balcony. Non-birthday variant: Nori asks everyone to please stop breaking time before lunch.

**User interactions:** Rotate gears; pull pendulum latch; ring small bell; open balcony.

**Continuity requirements:** Gear positions persist; chime timing follows restored pendulum rhythm.


## 15 — The Jungle Temple's Wobbly Bridge

**Set and environment:** Lush jungle ravine, ancient stone temple, moss-covered stairs, rope bridge, waterfalls, broad leaves and shafts of sunlight.

**Cast:** Ember, Pip, Nori

**Dramatic sequence and script direction:** Pip steps onto the bridge and immediately regrets it. Ember acts fearless while gripping the rope with both hands. User secures two bridge knots and moves a stone counterweight. Inside, a room of reflected sunlight opens a secret garden, not a trap. Birthday variant: the garden blossoms into a bright celebratory reveal. Non-birthday variant: the group takes a victory photo pose and then realises the bridge still needs crossing back.

**User interactions:** Tighten knots; move counterweight; rotate mirror; open garden gate.

**Continuity requirements:** Bridge sway reduces after knots are secured; waterfall and sunlight direction remain consistent.


## 16 — The Robot Repair Shop

**Set and environment:** Busy repair garage with tool walls, rolling carts, charging docks, a half-built friendly robot, overhead crane and open street shutters.

**Cast:** Byte, Crank, Grumble

**Dramatic sequence and script direction:** A small robot keeps handing the wrong tool to Grumble. Crank insists it is learning; Grumble says it is learning badly. User picks the correct three tools by matching shape silhouettes and helps attach a loose arm. The robot wakes and offers everyone a tiny flower. Birthday variant: robot projects a warm constellation of lights and presents a gift. Non-birthday variant: it follows Grumble around, who pretends to hate it.

**User interactions:** Choose tools; lower crane; connect arm; tap robot's chest light.

**Continuity requirements:** Tool positions and repaired arm persist; robot's personality stays consistent in later callbacks.


## 17 — The Festival of Floating Lanterns

**Set and environment:** Riverside town at dusk, arched bridge, lantern stalls, boats, paper lanterns, reflections on water and distant festival lights.

**Cast:** Pip, Mallow, Nori, Ember

**Dramatic sequence and script direction:** The team has one lantern that refuses to float straight. Pip keeps decorating it; Nori worries about the wind. User chooses a lantern pattern and releases it into a guided current. The camera follows it across the river as dozens of lanterns rise. Birthday variant: the lanterns gather into a large glowing celebration shape. Non-birthday variant: each agent makes a quiet wish and lets the lantern drift away.

**User interactions:** Choose pattern; light wick; release lantern; ring bridge chime.

**Continuity requirements:** Lanterns drift with the same river current; released lantern remains visible in the wide shot.


## 18 — The Underground Crystal Cavern

**Set and environment:** Vast subterranean cavern, luminous crystal columns, shallow reflective pools, rope walkway, mineral dust and a small explorer camp.

**Cast:** Ember, Crank, Moss

**Dramatic sequence and script direction:** A crystal hum vibrates through the floor. Crank wants to tap every crystal; Moss wants to nap against one. User taps crystals in a short visual rhythm to activate a safe bridge of light. A crystal echo repeats Grumble's voice from a previous episode as a playful callback. Birthday variant: the cavern blooms into a radiant chamber. Non-birthday variant: the team camps beside the warmest crystal and shares stories.

**User interactions:** Tap crystal sequence; lower rope walkway; light camp lantern; choose resting spot.

**Continuity requirements:** Crystal illumination follows the activated sequence; water reflections respond to light.


## 19 — The Grand Theatre Backstage Disaster

**Set and environment:** Old theatre backstage with velvet curtains, prop shelves, costume racks, pulley ropes, footlights and a grand stage beyond.

**Cast:** Pip, Grumble, Crank, Mallow

**Dramatic sequence and script direction:** The curtain is about to rise, but the cast has mixed up every prop. Grumble is wearing a crown and holding a fake fish; Pip is dressed as a tree. User sorts three props into the correct stage positions. The curtain rises on an intentionally absurd play-within-a-play. Birthday variant: the cast breaks character and performs a direct celebration for the user. Non-birthday variant: they take a bow and invite the user to choose the encore.

**User interactions:** Sort props; pull curtain rope; switch footlights; choose encore.

**Continuity requirements:** Costumes and prop placement stay consistent until the curtain call.


## 20 — The Little Train Through Autumn

**Set and environment:** Small steam train through amber woodland, falling leaves, stone tunnel, wooden station, warm carriage interior and distant hills.

**Cast:** Moss, Mallow, Pip

**Dramatic sequence and script direction:** Moss claims the train is moving too quickly despite its gentle pace. Pip leans out to catch leaves; Mallow pulls him back safely. User opens a window latch and catches a drifting leaf that reveals a tiny illustrated route. The train stops at a quiet lookout. Birthday variant: the carriage is decorated with autumn garlands. Non-birthday variant: they share warm drinks and watch leaves spiral past.

**User interactions:** Open latch; catch leaf; pull whistle; choose lookout-side seat.

**Continuity requirements:** Leaf direction follows train movement; steam and scenery parallax remain continuous.


## 21 — The Aquarium After Closing

**Set and environment:** Blue-lit public aquarium, giant curved glass tank, coral tunnel, jellyfish chamber, maintenance walkway and quiet staff room.

**Cast:** Mallow, Byte, Grumble

**Dramatic sequence and script direction:** A tiny maintenance drone has mistaken a bubble stream for a leak. Byte tries to explain; Grumble argues with the drone. User taps three valves to calm the bubble flow and guides the drone to its dock. A large ray glides overhead and casts a moving shadow. Birthday variant: bioluminescent fish form a celebratory swirl. Non-birthday variant: the agents sit quietly watching the tank.

**User interactions:** Adjust valves; guide drone; activate tunnel lights; tap the viewing glass gently.

**Continuity requirements:** Water caustics and ray shadow move continuously; valve changes alter bubble flow.


## 22 — The Wizard's Workshop (No One Read the Instructions)

**Set and environment:** Whimsical magical workshop, floating books, potion shelves, copper cauldron, stained glass, star map ceiling and a crooked staircase.

**Cast:** Crank, Pip, Nori, Grumble

**Dramatic sequence and script direction:** Crank combines two harmless glowing ingredients and creates a cloud of tiny bouncing stars. Nori searches for the correct recipe symbol while Grumble reads the instructions upside down. User rotates ingredient dials and stirs the cauldron in a simple gesture. The result is a harmless door to a pocket garden. Birthday variant: the garden opens with a magical celebratory flourish. Non-birthday variant: the agents spend the rest of the scene chasing floating stars.

**User interactions:** Choose ingredients; rotate dials; stir cauldron; open pocket door.

**Continuity requirements:** Ingredient colours and star cloud persist; the pocket door remains open for the closing shot.


## 23 — The Rooftop Garden at Sunrise

**Set and environment:** City rooftop greenhouse, planter boxes, water tank, string lights, skyline, laundry line, wooden bench and early golden sunlight.

**Cast:** Mallow, Moss, Pip

**Dramatic sequence and script direction:** Mallow notices a drooping plant. Moss says plants are lucky to have no calendar. Pip waters everything at once. User chooses a watering can and waters only the dry planters; flowers gradually open. A breeze carries one petal across the skyline. Birthday variant: the rooftop becomes a sunrise breakfast celebration. Non-birthday variant: the group enjoys a calm start and lets the user choose the bench.

**User interactions:** Choose watering can; water planters; switch string lights; open greenhouse vent.

**Continuity requirements:** Sunrise light warms gradually; watered plants remain visibly revived.


## 24 — The Great Bakery Flour Explosion

**Set and environment:** Busy bakery kitchen, mixers, proofing drawers, tiled oven, flour sacks, cooling racks and a front window glowing at dawn.

**Cast:** Pip, Grumble, Mallow, Crank

**Dramatic sequence and script direction:** Pip starts a mixer too fast and a flour cloud engulfs the kitchen. Grumble emerges with a white moustache. User lowers the mixer speed, catches a runaway dough ball and slides a tray into the oven. A timer bell rings; everyone rushes, then discovers the pastries are perfect. Birthday variant: one pastry is an elaborate centrepiece with candles and a warm group reveal. Non-birthday variant: they share the imperfect first batch and laugh.

**User interactions:** Lower mixer; catch dough; slide tray; open oven safely after the cue.

**Continuity requirements:** Flour settles gradually; tray remains in oven until the timed reveal; crumbs persist on the counter.


## 25 — The Last Light at the Observatory

**Set and environment:** Hilltop observatory at night, rotating dome, telescope, star charts shown as abstract constellations, red night lamps and a distant city.

**Cast:** Nori, Byte, Mallow, Ember

**Dramatic sequence and script direction:** The telescope dome jams just as a rare meteor shower begins. Byte crawls under a control panel; Nori worries they will miss it. User turns the dome wheel and aligns the telescope using three star shapes. The roof opens and meteors cross the sky. Birthday variant: one meteor leaves a gentle glowing trail that becomes the celebration reveal. Non-birthday variant: the agents quietly watch the sky and invite the user to make a wish.

**User interactions:** Turn dome wheel; align star shapes; switch red lamp; focus telescope.

**Continuity requirements:** Night lighting remains dark-adapted; meteor direction and telescope alignment remain consistent.



# 13. Required scene graph format for every episode

Implement each episode as structured data or an equivalent maintainable format containing:
- `episodeId`, title-card heading, eligibility tags, cooldown, estimated duration, cast IDs, location ID.
- `openingShot`: camera position, lens/framing, movement, lighting, ambience.
- `beats[]`: each beat has duration, camera, character blocking, facial expression, body animation, dialogue speaker/text, bubble anchor, sound cue, environment changes, and transition.
- `interactions[]`: hit region, accessible label, action, feedback animation/audio, state mutation, optional/required flag, fallback if ignored.
- `branches`: birthday, non-birthday, milestone, task completion, project completion, and relevant user-choice variants.
- `continuityState`: weather, time, props, character positions, costume/accessory state, unresolved plot hooks.
- `ending`: emotional payoff, exit/continue behaviour, archive metadata.

# 14. Dialogue style samples

Use these as tone references, not fixed repeated lines:
- Grumble: "I was having a perfectly peaceful afternoon."
- Pip: "This is going brilliantly! Mostly!"
- Moss: "Wake me when the dramatic part is over."
- Byte: "Technically, the machine is doing exactly what I told it not to."
- Nori: "Nobody panic. I have a list. The list is panicking."
- Ember: "Stay close. I know a shortcut. Probably."
- Mallow: "Come on. We can fix it together."
- Crank: "I meant to do that. The smoke is decorative."

Never make every character constantly sarcastic. Let tenderness, silence, wonder, relief, awkwardness, and sincere excitement have room.

# 15. Story pacing and cinematics

A typical full episode should run about 60–150 seconds, with a shorter mode available. Use a rhythm:
1. 0–8s: visual hook / establishing action.
2. 8–25s: character conflict or comic problem.
3. 25–55s: user interaction and escalation.
4. 55–90s: twist, reveal, resolution, or emotional beat.
5. 90–120s: optional birthday/milestone/task payoff and graceful exit.

Do not force every episode into identical pacing. Some should be quiet and atmospheric; some chaotic and funny; some adventurous and suspenseful. Vary shot grammar and story structure.

# 16. Final implementation instruction

First inspect the real project and report the existing architecture internally to your implementation process. Then implement the character system, story director, episode catalogue, rendering, interactions, persistence, automatic trigger flow, and archive as integrated working features. Generate or source all required original assets. Do not use static screenshots as substitutes for animated environments. If AI Studio cannot generate production-ready 3D assets directly, create an asset manifest and implement the runtime asset pipeline with clearly identified original assets required; do not silently replace them with blank gradients or static wallpaper. Keep the app buildable after each stage and verify all acceptance criteria.
