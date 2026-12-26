# Video Player Manual Verification Checklist

This checklist verifies the Phase 2 video player fixes across Gallery, Private Vault, and external `ACTION_VIEW` playback.

## 1. Screen Keep-On & Lock Behavior (`FLAG_KEEP_SCREEN_ON` / `keepScreenOn`)

Set the device **Display > Screen timeout** to **30 seconds** (or 15 seconds) to verify lock behavior quickly, and also run one **>7 minute** continuous playback soak test.

1. **Long Playback (>7 minutes without touch):**
   - Open a video longer than 10 minutes in the Gallery viewer and start playback.
   - Do not touch the screen. Confirm player controls auto-hide after 2.5 seconds while the display remains at full brightness and never dims or locks past the system screen timeout and past 7+ minutes.
2. **Pause Clears Keep-Screen-On:**
   - Tap the screen to reveal controls, tap **Pause**, and leave the screen untouched.
   - Confirm the screen dims and locks after the system display timeout.
3. **Playback Completion (`STATE_ENDED`) Clears Keep-Screen-On:**
   - Seek near the end of a short video and let playback finish naturally.
   - Confirm the screen dims and locks after the system display timeout once playback ends.
4. **Stop / Exit / `onStop` / `onDestroy` Clears Keep-Screen-On:**
   - Start playback, press the Home button (triggering `onStop`) or swipe back out of the viewer (`onDispose` / `onDestroy`).
   - Confirm the screen locks normally according to system timeout and does not remain held awake.
5. **Picture-in-Picture (PiP):**
   - Start playback and tap the **PiP** button (or swipe home with auto-PiP active).
   - While playing in PiP, confirm playback continues cleanly; tap pause inside PiP or dismiss the PiP window (`onStop`) and confirm the device sleeps normally at the system display timeout.
6. **Orientation / Rotation:**
   - Toggle Portrait/Landscape via the player orientation button and physical device rotation while playing and while paused.
   - Confirm playing keeps the screen awake in both orientations and pausing allows normal timeout in both orientations.
7. **Audio-Only Media:**
   - Open an audio-only container (no video track) with the player and start playback.
   - Confirm audio continues playing while the screen is allowed to dim and lock after the system display timeout (`hasVideoTrack == false`).
8. **Private Vault Playback:**
   - Unlock Private Vault, stream an `NZL3`/`NZL4` video (`vault://stream/`), and verify keep-screen-on while playing and clearing on pause / dialog close / vault lock.

## 2. Duration Display Toggle (`Total` <-> `-mm:ss` / `-h:mm:ss`)

1. Start playing a video and tap the screen to reveal the seek bar.
2. Confirm the right-side timestamp displays total duration by default (e.g., `2:35` or `1:05:12`).
3. Tap the right-side duration label; confirm it switches to negative remaining time (e.g., `-2:35` / `-1:05:12`) and counts down live every second and during scrubbing.
4. Tap the duration label again; confirm it switches back to total duration.
5. Switch back to remaining time, force-stop and relaunch Nizhal, open any video, and confirm the remaining-time preference persisted.

## 3. Aspect Ratio Mode Cycling

1. Open a video and verify the aspect ratio button cycles in order:
   **Fit** (default) -> **Fill** -> **Crop** -> **16:9** -> **4:3** -> **1:1** -> **Original** -> **Fit**.
2. Confirm a brief centered label pill displays the newly selected mode name for ~1.3 seconds on each tap.
3. Test all 7 modes in **Portrait**, **Landscape**, and **Fullscreen** (controls hidden), confirming video framing updates immediately without overlapping or clipping player controls.

## 4. Playback Position Memory & Completion Reset

1. Confirm **Settings > Viewer Preferences > Remember playback position** is enabled (default).
2. Play a non-Vault video past the 5-second mark (e.g., to `0:45`), navigate back to the Gallery, and force-stop/relaunch Nizhal.
3. Reopen the same video; confirm playback resumes near `0:45` instead of restarting from `0:00`.
4. Seek to the end and let playback finish (`STATE_ENDED`), then navigate back and reopen the video; confirm playback restarts cleanly from `0:00`.
5. Play a Private Vault video (`vault://stream/`) past 5 seconds and exit; confirm Vault playback positions are never persisted into unencrypted preferences.

## 5. Double-Tap ±10s Seek Animation & Smooth Background Playback

1. Double-tap the right side of the video during playback; confirm a translucent edge glow wave, animated triple chevrons, and `+10s` label animate without obscuring live playback.
2. Tap again twice in quick succession while the feedback overlay is visible; confirm the indicator accumulates smoothly (`+20s`, `+30s`) while the background video seeks using `CLOSEST_SYNC` without black shutter flashes or frozen frames.
3. Double-tap the left side to confirm `-10s` reverse chevrons and continuous playback resume cleanly.

## 6. Live Video Scrubbing Mode (Media3)

1. **Slow Drag & Fast Drag:** Drag the seek slider slowly and then quickly forward and backward; confirm full-screen video frames behind the controls update live throughout the drag without any thumbnail popup.
2. **Single Tap on Slider:** Tap directly along the seek track; confirm the video jumps cleanly to that exact frame without flickering the play/pause button.
3. **Play / Pause State Preservation:** Confirm dragging a **playing** video resumes playback on release without play/pause icon flicker, and dragging a **paused** video stays paused on release.
4. **Normal & Encrypted Vault Videos:** Verify smooth live scrubbing on both standard MediaStore videos and encrypted `NZL3`/`NZL4` Private Vault streams (`vault://stream/`).
5. **Large 1080p File:** Scrub a large 1080p file forward and backward and confirm frames settle cleanly on the final frame upon release without crashes or ANRs.
6. **Portrait & Landscape:** Repeat dragging in both Portrait and Landscape orientations, confirming controls never auto-hide mid-drag and timestamps update live.
7. **Mid-Drag Interruption (Background / Exit / Page Switch):** Press Home, swipe to another media item, or press Back mid-drag; confirm scrubbing mode disables cleanly, `isScrubbing` resets, and no transient mid-drag resume position is saved.
8. **Double-Tap & ±10s Skip Unchanged:** After scrubbing, verify ±10s buttons and left/right double-tap bursts continue seeking via `CLOSEST_SYNC` as before.
