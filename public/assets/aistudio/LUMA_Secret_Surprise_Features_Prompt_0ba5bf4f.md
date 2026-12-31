# LUMA — SECRET SURPRISE FEATURES
## Confidential creative add-on for the Living World implementation

You are extending the existing Luma Living World feature. This document is intentionally a surprise brief for the user. **Do not reveal the contents, feature names, mechanics, story twists, or examples to the user in previews, summaries, onboarding, settings descriptions, notifications, logs, or ordinary dialogue.** The user explicitly wants to discover these experiences naturally during birthdays and other meaningful events.

Treat this as a creative mandate: invent and implement a collection of genuinely delightful, polished, unexpected experiences that feel as if the Luma world has secrets of its own. Do not simply add more ordinary episodes or repeat the existing 25 episode concepts with different scenery.

## 1. Surprise design goals

Create a hidden catalogue of special experiences that can be discovered during:
- The user's birthday.
- User-configured age milestones and special-message occasions.
- Completion of a major long-term task or project.
- A meaningful streak, personal achievement, or other milestone already supported by real Luma data.
- Seasonal or calendar occasions only when the app has reliable date/context data and the user has enabled such experiences.

The surprise catalogue should include different scales:
- Tiny unexpected moments that last a few seconds.
- Secret interactions hidden inside ordinary episodes.
- Special character-only scenes where agents interact with each other before noticing the user.
- Multi-stage cinematic episodes that unfold over multiple eligible visits.
- Rare, high-effort celebration sequences reserved for major milestones.

Invent original mechanics, not just visual variations. Examples of possible *design directions* (do not copy these literally or reveal them): a character secretly preparing something over several visits; a world object that remembers a previous user choice; a hidden passage that appears only after a chain of events; a cast member breaking the usual scene structure for a sincere moment; a celebration that changes the environment around the user. Create your own better ideas.

## 2. Keep the surprises secret

- Do not show a list of secret features, locked rewards, spoiler descriptions, or "coming soon" cards.
- Do not reveal the surprise trigger in advance.
- Do not add a settings screen that explains each secret or how to unlock it.
- Settings may contain only neutral controls such as enabling/disabling surprise experiences, sound, reduced motion, and privacy.
- Do not expose hidden content in push notifications, lock-screen previews, analytics, crash logs, debug logs, or exported data.
- Do not use dialogue that gives away an upcoming surprise before its intended reveal.
- Do not describe the secret feature catalogue in any user-facing AI-generated implementation summary. Report only that hidden surprise experiences have been implemented, without spoilers.
- Do not make the surprise dependent on the user reading instructions or visiting a special settings page.

## 3. Event-aware surprise director

Integrate surprises into the existing story director and real Luma data:
- Use the saved birthday/profile information and explicitly configured milestone dates only.
- Use real task/project completion events and actual timestamps.
- Use existing streak or achievement data only if it is already reliably tracked.
- Never invent a birthday, age, achievement, streak, or personal event.
- If required profile information is missing, quietly skip that trigger. Do not interrupt the user to demand it.
- Give each surprise a unique event ID and persistent state so it cannot accidentally replay because of app restarts, duplicate notifications, timezone changes, or repeated screen opens.
- Use cooldowns and rarity weights so special moments remain special.
- Do not always select the largest or most elaborate surprise. Variety and pacing matter.
- A surprise may be deferred if the app is in a call, alarm, navigation, exam, or other critical flow.
- If the user chooses "not now", preserve the surprise and offer it at the next safe eligible opening.
- Never force a long cinematic sequence. Provide a discreet skip/exit option.

## 4. Birthday-specific hidden experiences

Build several distinct birthday experiences, not one reusable birthday template:
- Some should be loud, funny, chaotic and full of character energy.
- Some should be warm, sincere and emotionally memorable.
- Some should begin as an ordinary episode and reveal the birthday celebration only later.
- Some should involve the whole cast; others should focus on one or two agents.
- Some may include a callback to a previous story choice or a real milestone, provided the data exists and privacy settings allow it.
- Make the celebration feel like an event in the world: physical props, coordinated character acting, changing lighting, music, camera staging, environmental reactions and a satisfying reveal.
- If the user has configured an age-based special message, deliver it only at the exact configured age/milestone. Do not calculate or infer a milestone that the user did not configure.
- Avoid repeating the previous year's opening, reveal, dialogue, staging, or punchline.

## 5. Other-event surprise experiences

Design special episodes for major project completion and long-term goals. The agents should react to the scale and nature of the real event without exposing private details:
- Small task: a brief playful acknowledgement.
- Meaningful milestone: a short bespoke scene with a clear payoff.
- Major project completion: a larger multi-agent event or multi-part arc.
- Long-running effort: a story that may contain callbacks to earlier scenes, but never fabricate progress or claim the user did something they did not do.

Allow privacy-safe levels of reference:
1. Explicit mention only if the user has allowed the story to use the task/project title.
2. Vague celebration without naming the item.
3. No personal reference; celebrate in a general way.

Do not create manipulative streak pressure, guilt, punishment, or messages implying the user disappointed the characters by missing a goal.

## 6. Originality and quality bar

Every hidden surprise must have:
- A distinct premise and emotional intention.
- A real scene environment, not a static wallpaper.
- Character-specific performances and dialogue.
- At least one meaningful interaction where appropriate.
- A beginning, escalation, reveal/payoff, and graceful ending.
- Sound and visual design consistent with the Luma world.
- Continuity with character identities and previous story state.
- A clear reason it belongs to this event.
- A fallback for devices or rendering modes that cannot support its most ambitious effect.

Avoid cheap random popups, generic confetti overlays, basic "you unlocked something" cards, fake system notifications, fake messages from real people, and empty reward badges. Do not use a surprise merely to advertise another feature.

## 7. Surprise without compromising user control

- Add one neutral master preference: surprise experiences on/off.
- Respect quiet hours and reduced-motion settings.
- Never open over another app or while Luma is backgrounded.
- Auto-open only at a safe foreground moment and only when the event is eligible.
- Do not make essential app functions depend on viewing a surprise.
- Do not hide or lock user data behind a surprise.
- Never use external purchases, ads, subscriptions, or permissions as part of a surprise.
- Do not access contacts, photos, messages, location, microphone, or other sensitive data for surprise content unless an existing feature already has explicit permission and the user has clearly opted in for that exact use. Prefer not to use such data at all.
- Keep the experience fully usable offline if the existing app architecture is offline-first.

## 8. Implementation and verification

Inspect the existing Living World story director, event models, profile settings, long-term tasks/projects, persistence, and app lifecycle before implementing. Reuse the current architecture; do not create a second event database or duplicate task system.

Create a maintainable hidden-surprise registry with:
- Unique IDs.
- Trigger eligibility.
- Rarity/cooldown.
- Event association.
- Prerequisite state.
- Story content reference.
- One-time consumption state.
- Deferral state.
- Privacy level.
- Accessibility/reduced-motion fallback.

Test:
- Birthday trigger and non-birthday behaviour.
- Configured milestone trigger and non-matching age.
- Major project completion.
- Duplicate event delivery and process restart.
- Timezone/date change.
- Quiet hours and critical-flow deferral.
- User disables surprise experiences.
- Reduced motion and muted audio.
- Missing profile/event data.
- Offline operation.

## 9. Final instruction — protect the reveal

Be creatively ambitious. Invent multiple original surprise experiences that the user cannot predict from the ordinary episode catalogue. Make them feel lovingly authored, surprising, funny, cinematic, and emotionally rewarding.

**Do not tell the user what you invented. Do not provide a spoiler list. Do not preview the surprises.** Once implementation is complete, give only a brief non-spoiler confirmation that the secret surprise system is implemented, and identify any technical limitations without describing the hidden content.
