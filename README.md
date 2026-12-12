<p align="center">
  <img src="fastlane/metadata/android/en-US/images/icon.png" width="96" alt="AODLight icon">
</p>

# AODLight

Tell which app needs your attention while your phone is locked. AODLight puts a coloured notification light on your always-on display. Keep the phone’s own clock and icons visible, or let the light shine on a black screen.

<p>
  <a href="https://github.com/Grim1313/AODLight/releases/latest"><img src=".github/badges/github.png" alt="Download the APK from GitHub Releases" height="56"></a>
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium%3A%2F%2Fadd%2Fhttps%3A%2F%2Fgithub.com%2FGrim1313%2FAODLight"><img src=".github/badges/obtainium.png" alt="Get it on Obtainium" height="56"></a>
</p>

## Project

AODLight is an extended fork of [AODLed](https://github.com/7Ds7/AODLed) by BinaryUnit.
It adds the following features:
- **An option to keep the system’s always-on display clock and icons visible**
- Custom notification colours for individual apps
- An option to cycle through app colours when several apps have pending notifications
- A configurable timeout for the notification light
- Improved app lists with search and easier access to selected apps
- AOD detection on more devices and device-specific setup guidance
- A delayed test notification with diagnostics
- A pause in notification processing while AODLight is disabled
- Recovery of pending alerts after a restart or reconnection, with timeout and unlock settings preserved

## Make the light yours

- **Recognise the app by colour.** Give your messenger a green light and your calendar a blue one, use the colours from their notifications, or pick one colour for everything. When several apps are waiting, show the newest colour or cycle through them.
- **Choose a shape.** Try a ring around the camera, a single dot, ripples, a radar sweep, the screen edges or the outline of the camera cutout. Drag the indicator into place and adjust its size or thickness in the editor.
- **Set the rhythm.** Keep the light steady, add motion or make it pulse. For a pulsing light, choose the blink length, how many flashes make a burst and the pause before the next burst.
- **Choose what gets through.** Allow only selected apps or mute individual ones. Choose whether the light follows Do Not Disturb and whether to include notifications from other profiles.
- **Decide when it goes dark.** Stop the light on unlock or when you dismiss the notification. You can also limit it to 5, 15 or 30 minutes. A separate charging indicator is optional.

<p>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="30%" alt="Light styles and colour controls in dark mode">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="30%" alt="Positioning the notification light in the full-screen editor">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="30%" alt="Choosing notification colours for individual apps">
</p>

## AODLight quick guide

### 1. Get started

AODLight requires Android 12 or later and a phone with an always-on display (AOD). Turn on your phone’s AOD, open AODLight and switch **Enabled** on. Switching it off pauses notification processing. Switching it back on checks which notifications are still active.

Tap **Status** to see four checks: notification access, accessibility service, unrestricted battery use and the system AOD setting. Tap a row marked **Off** to open the relevant Android settings. If the AOD status is **Unknown**, check it in your phone’s settings.

### 2. Choose how the light looks

| Setting | What it does |
| --- | --- |
| **Style** | **Ring** draws a circle, **Dot** shows a single point, **Ripple** sends out expanding rings, and **Radar** shows a rotating sweep. **Edges** lights the screen border. **Cutout** follows the camera cutout on supported phones. |
| **Animation** | **Off** keeps the light steady. **Pulse** lets you set the blink length, flashes per burst and pause between bursts. **Motion** animates the selected shape. Ripple and Radar always move. Dot supports steady light or pulsing. |
| **Adjust position & size** | Drag to move the light and pinch to resize it. For **Edges**, pinching changes the border thickness. Use the arrows and **− / +** for one-pixel adjustments. **Reset** restores the current style’s default placement. **Done** saves your changes. |
| **Show system AOD clock and icons** | Keep your phone’s clock and icons visible alongside the light. Switch this off to show the indicator on a black background. |
| **Battery icon while charging** | Show a battery indicator while the phone is charging. |

### 3. Set the colours

| Setting | What it does |
| --- | --- |
| **App colours** | Use the colour from each app’s notification or icon. Open **Choose colours by app** to assign a colour to a specific app. Select **Automatic** to restore its default. |
| **Fixed colour** | Use one colour for all apps. Pick a preset or tap **Custom** to adjust hue, saturation and brightness, or enter a hex code. |
| **Cycle through notification colours** | When several apps have pending notifications, the light cycles through their colours. **Pulse** changes colour with each flash, **Ripple** after each burst of three rings, and other effects every three seconds. With cycling off, the light shows the newest eligible notification’s colour. |

### 4. Choose which notifications light up

| Setting | What it does |
| --- | --- |
| **Filter** | **All** allows every app. **Allow list** lets only selected apps light up. **Ignore list** lets you exclude selected apps. Silent and ongoing notifications, such as music playback or navigation, stay dark. |
| **Include other profiles’ apps** | Make work profile and Private Space apps available in the filters and colour picker after their first eligible notification. Switching this off clears their saved filters and custom colours. |
| **Light off** | **When dismissed** keeps the light on until you clear the notification. **On unlock** turns it off when you unlock the phone. A new eligible notification can light it again. |
| **Light timeout** | Choose **5**, **15** or **30 minutes**, or **Unlimited**. A new eligible alert restarts the timer. |
| **Do Not Disturb** | **Respect** lights up only for notifications that Android lets through. **Ignore** also shows the light for alerts silenced by Do Not Disturb. This setting only affects the light. |

### 5. Test your setup

Tap **Test notification in 5 seconds**, then lock your phone. After unlocking, check **Last test** to see whether the notification was sent and received, whether AOD was detected, and whether the app requested the light to be drawn. If a setting blocked the test, AODLight explains what needs attention.

> [!NOTE]
> AODLight works entirely on your device. It has no internet permission and does not read notification text.

 · [GPL-3.0-or-later license](LICENSE)
