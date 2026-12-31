# LUMA — CINEMATIC GESTURE & TOUCH INTERACTION PROMPT
## Add this as a separate implementation instruction in the existing Luma project

Implement the following gesture and touch interaction system for Luma's Living World. Integrate it with the existing navigation and the cinematic scene engine. Do not redesign unrelated app screens, replace existing navigation, or introduce gestures that conflict with Android system navigation.

## 1. Core interaction philosophy

The story should feel like a small world the user can touch and explore, not a video with decorative controls. Use direct manipulation where it makes sense: tap objects, drag mechanisms, swipe to make choices, and gently explore the environment.

Do not make every interaction a gesture. Taps should remain the reliable default. Gestures must be discoverable, forgiving, accessible, and optional. Every important action must also have an accessible tap-based alternative.

Do not display permanent tutorial text, floating instruction labels, debug overlays, or large control bars over the cinematic scene. Teach gestures through character gaze, pointing, object movement, a brief glow, a subtle hand-shaped hint, or a short one-time animated cue.

## 2. Gesture map

### A. Tap — primary interaction
- Tap a clearly interactive object to inspect or activate it.
- Examples: tap the workshop monitor, oven handle, door latch, lantern, map, telescope, lever, book, or character.
- Give immediate visual and audio feedback: the object responds, the character looks toward it, and the environment changes.
- Tapping a character may trigger a short contextual reaction, not an endless random dialogue.
- Avoid tiny hit targets. Make interactive regions comfortably large and forgiving.

### B. Horizontal swipe — contextual choices
Use a short horizontal swipe only when the scene presents a genuine choice or a set of alternatives.
- Swipe left/right to browse route options, objects, seats, game tokens, lantern patterns, or other scene-specific choices.
- The selected choice should move into focus with a small animated transition.
- Confirm the choice with a tap, or allow a deliberate second swipe only when the choice is unambiguous.
- Never use horizontal swipes to unexpectedly dismiss the whole story.
- Do not show a carousel when there is no meaningful choice.

### C. Drag — physical mechanisms
Use drag gestures for objects that should feel physically manipulated:
- Pull a rope, slide a tray, move a ladder, rotate a wheel, guide a water droplet, move a mirror, or connect a mechanism.
- Constrain movement to believable paths and limits. Add resistance, easing, snap points, and tactile feedback where appropriate.
- If the user releases too early, let the object settle safely or return gently to its start position.
- Do not require pixel-perfect precision. Use forgiving snap zones.
- If a drag action is difficult or inaccessible, provide a tap-to-step alternative.

### D. Vertical swipe — reveal or inspect, only when appropriate
Vertical swipes may be used for a local in-world object, never as the default global navigation gesture inside a cinematic scene.
- Swipe up on a map, scroll, letter, control panel, or stack of objects to reveal more of that object.
- Swipe down to close or return that local object to its previous state.
- Use a clear visual transition so the user understands that they are opening/closing an in-world detail.
- Do not make the user scroll through dialogue. Dialogue should arrive in short timed speech bubbles.
- Do not use vertical swipe to skip a story accidentally.

### E. Pinch — optional environmental inspection
Where the rendering stack supports it, allow a gentle pinch-to-zoom on selected scenic objects such as a telescope view, map, constellation, or distant landmark.
- Restrict zoom to a small, designed range.
- Provide a reset-to-composition tap target.
- Do not allow the camera to zoom through walls, clip into characters, or lose the scene.
- Never make pinch mandatory for story progression.

### F. Long press — secondary character/object reactions
A long press may reveal a small contextual reaction or inspectable detail.
- Examples: hold on Moss to see him slowly open one eye; hold on a mysterious object to make a character explain it; hold on a glowing crystal to hear its hum.
- Keep this optional and brief.
- Do not assign destructive actions to long press.
- Do not require long press for essential controls.

## 3. Cinematic navigation and story controls

Keep the story full-screen. Do not add a persistent bottom toolbar or conventional media-player controls.

Provide only discreet controls when needed:
- A small, unobtrusive pause/resume control.
- A clear but visually quiet exit/back control.
- A "not now" or postpone action when an automatically triggered story opens.
- A replay option in the story archive, not permanently overlaid during the scene.

Gesture behaviour:
- A deliberate edge swipe from the Android system gesture area must remain available for Android Back.
- Do not hijack system back gestures.
- Inside the scene, a deliberate swipe from the central scene area may browse a current choice, but must not exit the episode.
- If a user presses Android Back, pause and show a minimal confirmation only if progress or an interaction would be lost. Otherwise return safely.
- Never treat an ordinary touch, accidental brush, or scroll as a request to exit.

## 4. Scene-specific interaction examples

Use these patterns contextually; do not force all of them into every episode.

**Workshop**
- Tap the monitor to wake it.
- Drag a slider or turn a virtual dial to inspect the fictional signal.
- Drag the pizza peel to rescue the tray.
- Tap the speaker control to trigger a sound or reveal.
- Swipe between two optional workshop tools only if the scene presents a choice.

**Snow expedition**
- Swipe left/right to choose the ridge or sheltered trail.
- Drag the shelter latch to open the door.
- Tap the stove to light it.
- Drag a blanket toward Moss to give it to him.
- A gentle vertical swipe on the map may reveal the route detail.

**Medieval keep**
- Tap suspicious props to inspect clues.
- Drag a rope to operate the pulley.
- Swipe between available throne/costume choices.
- Tap the bell to call the court.

**Forest**
- Tap or lightly drag across glowing mushrooms to play a short sequence.
- Drag a lantern handle to lift it.
- Tap stepping stones in the suggested order.
- Avoid requiring fast reactions or precise timing.

**Airship**
- Drag valve handles through a limited rotation.
- Drag the rope to secure it to a visible cleat.
- Tap the compass to inspect the route.
- Use a forgiving snap point for each repaired mechanism.

## 5. Gesture feedback and motion

Every gesture needs a clear beginning, response, and completion:
- On touch-down, the object may brighten, compress slightly, or respond to the character's gaze.
- During drag, show believable movement, contact, and resistance.
- On successful completion, play a restrained sound and a satisfying animation.
- On an invalid action, respond gently; do not flash red, shake aggressively, or make the user feel punished.
- Use spring/easing motion with restrained overshoot. Avoid excessive bouncing.
- Respect system animation settings and provide a reduced-motion mode.
- Keep gesture response smooth and avoid blocking the UI thread.

## 6. Dialogue and gesture coordination

- Characters may guide the user through gestures naturally: point at the lever, look toward the door, reach for the map, or hold out an object.
- Do not add tutorial paragraphs.
- A short speech bubble may explain an unusual interaction once, for example: "Could you pull that lever?"
- After the user has learned a recurring interaction, do not repeat the same instruction every time.
- Do not let speech bubbles cover the object the user needs to touch.
- If multiple agents are present, only the active speaker should own the current dialogue bubble.

## 7. Accessibility and alternative input

- All essential interactions must have a tap alternative.
- Provide accessible labels for interactive objects without displaying those labels as scene text.
- Support screen readers and sensible focus order.
- Avoid colour-only feedback; combine shape, movement, iconography, and audio.
- Do not require rapid swipes, multi-finger gestures, or sustained holds.
- Provide settings for reduced motion, muted interaction sounds, and simplified interactions.
- Ensure touch targets meet Android accessibility guidance and remain usable on small screens.

## 8. Gesture conflict prevention and technical requirements

Before implementing, inspect existing Luma navigation, nested scrolling, bottom navigation, Android edge-to-edge settings, and system gesture handling.
- Scope gestures to the active scene or a specific interactive object.
- Use gesture priority deliberately: system navigation first at system edges; local object gestures only inside their own hit regions; scene-choice gestures only when a choice is active.
- Do not intercept vertical scrolling in existing Luma screens.
- Do not change existing calendar, college, settings, or other screen gestures.
- Prevent a drag from also triggering a tap on release.
- Prevent double activation from repeated touch events.
- Cancel an interaction safely if the app loses focus, the scene closes, or the pointer is interrupted.
- Persist meaningful choices, but do not persist temporary pointer coordinates.
- Test with TalkBack, large font settings, one-handed use, small screens, and Android system navigation gestures.

## 9. Acceptance criteria

The gesture system is complete only when:
1. Taps are the reliable default and all essential actions have a tap alternative.
2. Horizontal swipes are contextual choices, not accidental episode dismissal.
3. Drag interactions feel physical, forgiving, and constrained.
4. Vertical swipes are limited to local in-world inspection/reveal interactions.
5. Pinch and long press are optional enhancements, never mandatory.
6. Android Back and edge navigation continue to work.
7. Existing Luma scrolling and navigation are unaffected.
8. No permanent tutorial overlays or cluttered control bars appear over scenes.
9. Reduced-motion and accessibility alternatives work.
10. Every gesture produces clear visual feedback and a graceful fallback.

Implement this as part of the existing Living World interaction engine. Do not merely document the gestures or create a non-functional prototype.
