# Product requirements

The **MVP** notes identify the minimum behavior within each requirement. The full requirements continue to describe the intended app.

## CORE-001 Calendar reminders

**MVP** — Deliver this requirement end to end, from an Android calendar reminder to an alert on Pebble Time 2. On first launch the Android companion requests read access to the phone’s calendars. If access is denied, it explains how to grant it. After permission is granted, it reads event occurrences and their configured reminders from Android’s calendar provider and syncs upcoming reminders through the official Pebble Android app to the paired watch.

To verify a first installation on a Pixel 9 Pro running Android 17 and paired with Pebble Time 2, create a timed event in a visible phone calendar for 10:30 with a ten-minute alert. Grant access and sync before 10:20, return to the watchface and lock the phone. At 10:20 the watch must show the event title and repeatedly vibrate until dismissed. After dismissal, another sync must leave that reminder silent. Repeat with an event that has no reminder and verify that it stays silent.

At the configured reminder time, the watch displays a persistent, vibrating alarm that identifies the event, even when the watchapp was closed. An event without a reminder produces no alarm.

## CORE-002 Calendar selection

**MVP** — Use all calendars marked visible in Android. Calendar selection controls can follow the MVP.

Include all calendars enabled in Pebble by default when its selection is available through a supported interface. Otherwise, the Android companion defaults to all calendars marked visible in Android. On the Calendars screen, group calendars by account. Each account has a checkbox that shows whether all, some or none of its calendars are selected. Checking it selects every calendar in that account, and clearing it deselects them. Users can still change individual calendars independently. Excluding a calendar cancels its pending calendar reminders; CORE-003 governs existing snoozes.

## CORE-003 Snooze and dismiss

Each alarm offers Snooze and Dismiss on the watch. Snooze stops the current alert and rings again after the configured interval, measured from the button press. The interval defaults to ten minutes and can be changed in app settings. Dismiss ends the current reminder. After dismissal or snooze (manual or automatic), immediately show the next already-due alarm if one is queued. Otherwise return directly to the watchface, even when future reminders are scheduled.

An unanswered alarm automatically snoozes after a configurable timeout, 30 seconds by default. Its snooze interval starts when the timeout expires. When a later reminder for the same event occurrence triggers, dismiss any earlier ringing or snoozed reminders for that occurrence. Supersession also removes earlier queued reminders for that occurrence. Show one reminder at a time. A queued calendar reminder may be removed by reconciliation if its occurrence has ended or is no longer eligible. Otherwise queue due reminders for other occurrences until the foreground reminder is snoozed (manually or automatically) or dismissed. Start each reminder’s unanswered timeout when it becomes visible. A snoozed reminder keeps its deadline across calendar edits, deletions and filter changes; a later reminder that triggers for the same occurrence still supersedes it.

## CORE-004 Schedule maintenance

**MVP** — Sync on first grant of calendar access and on reconnection to the watch. Load upcoming reminders at startup and maintain the schedule while the watchapp is closed. While connected, apply additions, edits and cancellations in time for imminent reminders. Repeated syncs must neither duplicate a pending alarm nor replay a handled one. Catch-up for missed reminders can follow the MVP.

Per scan, examine at most the next 200 ongoing or future visible, noncancelled occurrences with reminders on selected calendars, ordered by start time. Long advance reminders within that set qualify even when the occurrence starts months from now. Refresh upcoming reminders on startup and when relevant settings change. Keep the schedule current while the watchapp is closed without requiring continuous watchapp execution. On receiving updated calendar data, replace obsolete pending alarms and avoid scheduling the same reminder twice.

On late discovery, reconciliation or watch startup, consider only the latest scheduled reminder at or before the current time for each eligible event occurrence. Skip catch-up if the occurrence has already ended, including at its exact end time. An occurrence already in progress is still eligible. Ring the missed reminder if its deadline falls within the configurable catch-up window (12 hours by default) and it has not already been handled. Never fall back to an older reminder when the latest has already been handled. A pending snooze has its own deadline; syncing must not replay its original alarm.

While connected, propagate reminder additions, edits and cancellations promptly enough to handle edits made shortly before the reminder falls due. For example, with the watch connected and the phone locked, if Android exposes a 09:45 edit moving a reminder to 09:50, ring at 09:50 and suppress the old alarm. If the reminder is cancelled instead, suppress it.

Routine sync leaves the current watch screen visible. The companion may briefly open Calendar Alarm to correct an edited or cancelled future reminder previously confirmed on this watch, or at watch startup to initialize its offline cache. Close a sync-only session on completion or timeout. An alarm due during the session takes priority. A new reminder eligible for offline delivery also opens a sync-only session if its deadline precedes the earliest confirmed future reminder. Other additions, unchanged receipts, settings changes alone, and ordinary reconnects do not justify opening a sync-only session.

The Android companion communicates through PebbleKit 2 with package-scoped permission. Users must be able to synchronize reminders with legacy PebbleKit disabled.

## CORE-005 Distribution

**MVP** — Publish the Android companion and its compatible watchapp together in a tagged GitHub Release. From that release, a user can install the signed companion APK, install the matching emery-compatible PBW through the official Pebble Android app, grant calendar access and receive the CORE-001 test reminder. Verify installation and upgrade on the Pixel 9 Pro running Android 17. Include the supported Android versions, installation steps and the repository URL to add to Obtainium. A later companion release must install as an update over the earlier version and preserve calendar selections and alarm settings.

Users can obtain both the Android companion and its compatible Pebble watchapp from the selected release channel. Prefer Google Play, then the main F-Droid repository, when publishing requires neither a publisher fee nor admission approval. Otherwise distribute project releases with Android updates available through Obtainium.

Testers can opt into GitHub prereleases in Obtainium and install the matching PBW from the same tag. The Pebble Appstore and default Obtainium feed carry stable releases. For a single target version, users can upgrade in place through numbered betas, numbered release candidates, and the final stable APK.

When the Android companion opens, check the connected watchapp release independently of calendar permission. At the top of Settings, show differing versions (or an older watchapp that cannot report its version) and link to the companion’s matching GitHub release for the PBW. Matching versions need no warning.

## CORE-006 Reminder filters

**After MVP** — The first version includes reminders from visible calendars regardless of attendance, duration type or availability.

The Android companion is the primary place to configure which reminders reach the watch, including calendar selection and event filters. Within the selected calendars, users can independently include or exclude events according to their own attendance response. Accepted invitations and events organized by the calendar owner always pass the attendance filter. When the provider cannot establish the owner’s response, include the reminder as well. The configurable choices are tentative, declined and unanswered invitations.

Timed events always pass the duration filter. Users can choose whether to include all-day events and can filter by calendar availability (free, busy, tentative, or unknown). Availability describes how the event blocks calendar time and is independent of the user's attendance response.

Within each filter, any selected value matches. Across filters, every filter must match, including calendar selection. Selecting all values leaves that filter unrestricted. Selecting no calendars or no availability values suppresses all reminders. Ignore any previously saved exclusions for accepted, timed or unclassified events. For example, an accepted all-day meeting is excluded when all-day events are disabled. An accepted timed meeting can still qualify if its calendar and availability are included.

When a filter or a relevant event property changes, reconcile the watch schedule under CORE-004. Remove pending calendar reminders that no longer qualify, preserve existing snoozes under CORE-003 and apply the CORE-004 catch-up rule to newly eligible reminders.

## CORE-007 Ringing alarm screen

Show the event name and the occurrence’s start time on the ringing screen. For timed events, also show how far the event start is from the current watch time, including after a snooze. For all-day events show the calendar date and a relative label with day-level precision, using the current local date. Use a right-hand action bar like the built-in Alarms app, with Snooze aligned to Up and Dismiss aligned to Down. Back also snoozes. Select leaves the alarm ringing.

Use standard Pebble system fonts. Place the regular-weight day and start time at the top, the bold event title in the middle, and the large relative time at the bottom. Use a smaller bold title when the event name is longer than “Design review” (13 characters). Reserve space for both times. Truncate an overlong title with an ellipsis. Omit subsequent reminder times. Use a relative-time formatting library for the countdown, including offline. Abbreviate minute and minutes to “min” in future and elapsed times. Spell out other units, including hours and years. In the approved “Design review” example, show “Thu 10:30” in regular weight and “In 10 min” in larger type. Use this example as the first Appstore screenshot on every supported platform. For Pebble Time 2, follow it with a longer event title and then an all-day event labeled “Tomorrow”.

## CORE-008 Test reminder

The Android companion offers a Test reminder button that works without calendar access. When pressed with the watch connected, it schedules a reminder titled “Test reminder” five seconds ahead through the normal watch alarm path and reports whether the watch confirmed it. If the watch is disconnected when the button is pressed, report “Watch disconnected” immediately. If it disconnects during the countdown, report that the test expired. In both cases the user can retry, and reconnecting must never ring that test. The test leaves the phone calendar untouched.

## CORE-009 Android settings

Provide top-level navigation for Settings, Calendars and Upcoming. Calendar selection belongs on the Calendars screen. Place Test reminder and Sync now side by side below the app title and above the tabs. Show the test result below the actions on any tab. Sync now may open the watchapp to refresh its offline reminders immediately. Distinguish phone alarm scheduling from offline delivery status. Enable Sync now when calendar access is granted and show calendar sync status on Upcoming. Upcoming groups eligible reminders in deadline order. Show the next 24 under “Next for watch” and up to ten more under “Later reminders”, with the same parent and indented child hierarchy as calendar accounts. Omit empty groups and show a count of any further reminders found by the scan. Show the event title and reminder time on the left. Right-align the calendar name alongside the title. Show the delivery status in italics on its own right-aligned row below the reminder time. Show “Sync pending” until delivery, “Synced on” with the local date and time of the last acknowledgement of this version, and “Sync failed” after an attempted delivery finishes without confirmation. Keep the last confirmed time across reconnects and companion restarts. Scope receipts to the watch and its app installation. Older receipts without a timestamp show “Synced” until refreshed.

Use Material Design controls in the Android companion. Display snooze, unanswered timeout and catch-up as readable durations. Users can choose hours, minutes and seconds, save their choice or cancel without changing the setting.

## CORE-010 Phone-triggered alarms and offline delivery

At an eligible reminder’s deadline, the phone triggers the alarm on the connected watch, including when the phone is in deep Doze. The alarm may bring Calendar Alarm to the foreground. Show the alarm immediately and use that same session to refresh the watch’s upcoming reminders. If the phone subsequently disconnects, the watch must ring for the next reminder confirmed for offline delivery. A phone trigger and a cached wakeup for the same reminder produce one alarm and preserve any snooze or dismissal. A connected alarm must still ring at its deadline when the watch cannot accept more upcoming reminders. Preserve active snoozes and cache the next 24 eligible future reminder deadlines found by the scan, or fewer if watch capacity is lower, regardless of how far ahead they fall.

Opening the watchapp shows the title “Calendar alarm” and the section heading “Upcoming” above a full-width list of stored future reminders and snoozes, ordered by deadline, with the title and local reminder time. The standard Pebble menu supports Up and Down, native scroll indicators, and touch scrolling on touch-capable watches.

## CORE-011 Supported devices

Ship the watchapp for Pebble 2 Duo, Pebble Round 2 and Pebble Time 2. Add later models once their SDK target is available and verified. The Android companion requires Android 15 (API 35) or later. Its launcher label and screen title both read “Calendar Alarm Companion for Pebble”.

## CORE-012 Companion battery exemption

On foreground launch, request Android’s battery optimization exemption for the companion if it lacks it. Declining keeps the app usable. Settings shows the current exemption status independently of calendar permission and offers a retry button while the companion is not exempt.

## CORE-013 Snooze and dismiss animations

Give manual Snooze and Dismiss distinct confirmation animations on the watch. Apply the action on the button press. Preserve the CORE-003 transition to the watchface or the next due alarm without requiring another input.

## CORE-014 Alarm screen color

On color-capable watches, match the ringing screen background to the Android event color when available, falling back to the calendar color and then to a default background. Adjust the text color for contrast against the displayed background. Keep event details and button actions legible on both color and monochrome watches. Colors follow the event automatically with no manual override.

## CORE-015 Alarm backlight

Configure alarm backlight duration in Android Settings from 0 to 60 seconds, default 5. Zero disables alarm-controlled lighting. Start the interval when each alarm becomes visible, including after snooze. Release the light when the interval or alarm ends. A foreground sync-only session must leave the backlight off if it was off. If a real alarm becomes visible during the session, apply its configured backlight interval.

## CORE-016 Alarm vibration

Let users select triple pulse (default), short pulse, double pulse, long pulse, short–long or long–short in Android Settings. Repeat the selected pattern every three seconds while ringing. Snoozing or dismissing the alarm must stop its vibration immediately.

## CORE-017 App metadata and developer attribution

Use the project’s approved app names and developer attribution in the Pebble and Android packages and their distribution listings. Verify the developer name shown by the official Pebble app after sideloading the PBW. Credit yrodiere. The public description must explain device compatibility and the hobby project’s support and contribution policy. Describe the bundled plugin as exposing the next few reminder-bearing events ordered by next reminder time. Keep watchface-specific instructions in the README.

## CORE-018 Upcoming events plugin

Expose up to five distinct reminder-bearing events whose starts fall after now and within the next 24 hours, using the companion’s calendar selection and reminder filters. Make the first through fifth positions selectable in Pebble Favorites even before all positions have events. A favorite follows its position as events change. Show the current event name for occupied positions and leave unused positions blank. Rank by next reminder, retaining the final reminder’s position after it rings or is dismissed until the event starts. Break ties by occurrence ID. Expose title and local start time throughout, and the next reminder time only while one remains. Reevaluate the window and order as time passes. Publish the agenda through ordinary sync without extra launches, messages or agenda-specific setup, including when alarm storage is full. Offer HH:MM text for Blockface and require caller calendar permission.
