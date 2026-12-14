# Chimi Menu (Fabric, Minecraft 26.2)

Client-side mod. Press G to open the menu.

- Auction: pick the item from your inventory, set any duration (seconds or presets), start. Incoming "X paid you AMOUNT" messages count as bids; highest total wins.
- Profit: live HUD showing your real balance change this session. Reads the balance line on the right-side scoreboard and your /bal replies. DonutSMP API is optional (useApi in config, off by default).
  Type /api in game; the key is captured automatically or paste it in the Profit tab.
- Lyrics: synced Spotify lyrics on screen or floating around your character (Lyrics page).
- Inventory: add an image from your PC (Add image button or drag a file onto the menu) as your inventory background; darkness and scope options.
- Customize: accent color, panel opacity, HUD corner. Saved to config/chimismenu.json.

Requires Java 25, Fabric Loader 0.19.5+, Fabric API.
Build: `gradle build` -> build/libs/chimis-menu-1.7.0.jar

## v1.7.0: sales count again, Spotify lyrics, sky removed
- **Sky is gone.** The Sky page, the sky renderer and its config options were removed (old config files still load fine).
- **Sales on DonutSMP count toward profit.** The popup in the middle of the screen (action bar / title / subtitle) is now read directly (new file: PopupScanner.java). A popup that is only a money symbol and a number ("$1.2K", "+$500", a coin glyph from the server's font then "1,234") is a sale; "-$500" is a purchase. This no longer depends on typing /sell first. The Profits page shows "Last popup: ..." with (counted) or (NOT understood), so if your server words it differently you can see exactly what the mod saw. Same text arriving again within 1.2 s counts once, because servers resend the action bar. Purchases (auction house, shop) still lower profit as before. Start a session first: profit only moves while one is running.
- **Win shows are shorter.** AUCTION WON and COSMIC WIN now last 3.5 seconds (was 5); the win sound is trimmed to match with a short fade-out. Look and animation are unchanged.
- **Quieter win sound.** It now plays at 35% volume. Change "aucWinVolume" (0-100) in config/chimismenu.json.
- **HUD editor:** the arrow and -/+ buttons are gone. Drag a box to move it, drag any corner of the selected box to resize it.
- **Spotify lyrics.** New Lyrics page (under Spotify). Lyrics come from LRCLIB (lrclib.net, free, no key); the artist and song title are sent there to look them up.
  - Show lyrics: Off / On screen / Around me. On screen is a box (1, 3 or 5 lines, 3 widths) you can drag in Edit HUD positions ("Lyrics"). Around me makes each line appear in the world around your character and slowly circle you (distance, size and spin are adjustable; first person only, drawn over the world like the block outline).
  - Text colour and the colour of the line being sung.
  - The song position is estimated (Spotify's window title doesn't give it): it starts at 0 when the song changes and pauses with Spotify. Use Earlier / Later (0.25 s steps) and Restart if it drifts, for example after you seek inside a song.

## v1.6.7: live chat and recipe book fixes
- TikTok chat no longer needs Python. It connects in Java through Euler Stream (free key in the new "TikTok key" box, Live Chat page).
- YouTube chat now starts from the normal watch page (with the old popout page as a backup) and shows a clear reason when it can't connect.
- The inventory background now follows the panel when the recipe book opens, instead of staying in the middle.

## v1.6.6: Minecraft chat is saved
Every chat line (payments, server messages, player chat) is saved to config/chimismenu/chatlog.txt as it arrives. When you join a server, the last 100 lines are put back in your chat window in grey with their time, so you can see what you missed after lagging out or crashing. Put-back lines are not counted as payments again.

## v1.6.5: live chat is saved
TikTok / Twitch / YouTube chat is saved to config/chimismenu/livechat.json when you leave a world or close the game (and every minute), and comes back the next time you join a world.

## v1.6.4: block outline, sky and auction hologram follow Zoomify
The block highlight (and the sky + hologram) now use the FOV the game is really drawing with, so they stay on the block while zooming with Zoomify, a spyglass, sprinting or speed effects. If the game's FOV method can't be found, it falls back to the FOV setting and writes `[Chimi Menu] Live FOV lookup failed ...` to the game log.

## v1.6.2: selling changes your profit
- Sales to the server now count toward profit, like purchases already did. Recognised lines (only YOUR sales):
  "You sold 64 Diamond for $5,000", "Sold x1 Elytra for $2M", "[Shop] Sold 3 Gold for 900", "Your Totem sold for $1.5K", "You earned $500 from selling Diamond".
- Other players' sales and anything typed in chat ("Bob: I sold ...") are ignored.
- A sale is never treated as an auction bid.
- If your server words it differently, set "sellRegex" in the config: group 1 = the number, optional group 2 = k/m/b.

## v1.6.1: animated holiday HUD themes
- Customize > HUD theme now has **Classic / Holiday** tabs and an **Anim On/Off** switch. New file: HolidayFx.java.
- 8 holiday themes, each with its own colours and an animated scene drawn behind every HUD (profit, Spotify, auction, keystroke boxes, live chat) and behind the menu:
  - **Thanksgiving**: falling autumn leaves and turkeys waddling along the bottom.
  - **Christmas**: snow, twinkling string lights along the top and falling ornaments.
  - **Halloween**: flapping bats, floating ghosts, glowing jack-o'-lanterns and rising embers.
  - **Valentines**: floating hearts and twinkles.
  - **New Years**: fireworks, confetti and gold sparkles.
  - **Easter**: drifting petals and eggs, a hopping bunny.
  - **4th of July**: red/white/blue fireworks, confetti and sparkles.
  - **St Patricks**: falling shamrocks, spinning gold coins and sparkles.
- Small HUD boxes only get the small particles (leaves, snow, hearts...); the sprites (turkeys, ghosts, bunny...) show on bigger boxes and the menu.
- Config: themeFx (true/false). The scenes are drawn from the clock with plain fills (no textures, nothing to tick), so the cost is small.

## v1.6.0: Live Chat (TikTok, Twitch, YouTube)
- New **Live Chat** page in the menu (G). Type your TikTok username, your Twitch channel name, and paste your YouTube live link, then press Connect on each. Status shows under the box (green = connected). Chat from all three shows in one box on your Minecraft screen: `[TT]` / `[TW]` / `[YT]` tag, name, message.
- Page options: Chat HUD on/off, Test message, Clear, Lines on screen (4-12), message fade (10s - Never), box width. **Move / resize** opens the HUD editor, where the new "Chat" box can be dragged like the others.
- Twitch: reads chat anonymously, no login or token. Reconnects by itself.
- YouTube: reads the public live chat page (no API key). Accepts watch / youtu.be / live links, the 11-character video id, or a channel link (youtube.com/@name) while that channel is live. This is not an official API, so YouTube can break it; the status line says what failed.
- TikTok: no Python needed. Type your TikTok username and press Connect. TikTok signs its live connection, so the mod connects through Euler Stream (wss://ws.eulerstream.com), which needs a free account key: sign up at eulerstream.com, copy your API key and paste it in the "TikTok key" box on the Live Chat page (once). The status line shows why a connection failed (not live, bad key, too many connections).
- Emoji are left out of chat lines (the game font draws them as boxes). Config: liveHud, liveLines, liveFade, liveWidth, liveX / liveY / liveScale.

## v1.5.15: high-quality skies
- Skies are now painted into a cube map once (about a second, on a background thread) and drawn as a smooth texture instead of coloured blocks. New file: SkyBake.java.
- Golden Sunset: sun glow with long streaky clouds lit from the sun. Galaxy and Neon: wispy gas clouds, dust lanes and dense stars. Pink Dusk: soft pastel version of the sunset. Aurora: curtains drift slowly. Blood Moon and Midnight: gradients with stars (Blood Moon has dim clouds).
- New preset: Storm Clouds (dark blue sky with big sweeping white clouds).
- Config skyCells now sets the sky texture size: 9000 = about 640x360 (default), 20000 = about 960x540, 4000 = fastest.
- If the sky colours look swapped (orange looks blue), set ABGR = true at the top of SkyOverlay.java.

## v1.2 changes
- New full-screen style menu: sidebar pages (Overview, Auction, Profits, Customize, Inventory, Sky), rounded cards, bottom stats strip.
- Overview: greeting, Today / This week / This month earnings (saved per day in config), recent payments.
- Auction: set-up card (name, starting bid, worth, start delay, duration picker), inventory item picker with search,
  live status card with progress bar and leaderboard, Announce button (one chat message per click).
- Customize: HUD themes (Amethyst, Midnight, Ruby, Ocean, Sunset, Mono), theme colour dots, panel opacity, HUD corner, live HUD preview.
- Inventory: thumbnail gallery of saved backgrounds, Add / Clear / Delete, drag and drop still works.
- Sky: Aurora, Galaxy, Sunset, Neon, Blood Moon drawn as a world-fixed star and nebula overlay (not the real sky renderer).

## v1.3 changes
- Spotify page (Windows desktop app): shows the current song on a HUD and in the menu; Previous / Play-Pause / Skip buttons and keys ([ and ] by default, change in Controls). Reads the Spotify window title and sends media keys, no login or API key.
- Customize: edit the text of the Profit HUD ({profit} {perhour}) and the Spotify HUD ({title} {artist}) for playing and paused. Idle text is on the Spotify page.
- Outline page: block highlight with styles Outline+Fill / Fill only / Outline, thickness Thin / Normal / Thick / Chunky, fill strength Light / Medium / Strong, 15 outline colours and 15 fill colours incl. fading Rainbow. Off by default; turn on in the menu.
- Crosshair page: Vanilla plus 14 styles (cross, thick cross, gap cross, cross + dot, dot, circle, circle dot, X, square, T, arrow, heart, diamond, chevron), sizes Small / Medium / Big, 11 colours incl. Rainbow.

## v1.4 (in progress)
- Step 1: Auction rebuilt. New menu (U) with item grid, display name, timer, theme, HUD scale, board size, bid alerts, Test Bid / Test Win and Start / End now / +15s / Cancel. K starts or ends. In-game auction HUD with timer bar, top bidders and bid pop-ups.
- Step 2: Inventory background now fills only the inventory panel (not the whole screen) and sits behind your items. Works in the inventory, crafting table, chests, furnaces and every other inventory-style screen (new "Scope: All screens" default). Every slot gets a box so you can see your inventory.
- Step 3: Sky rebuilt. The sky is painted over every visible sky pixel (gradient, aurora curtains, galaxy band, stars, moon) and hidden behind terrain, trees and roofs using a live horizon scan. 8 presets: Aurora, Galaxy, Golden Sunset, Pink Dusk, Neon, Blood Moon, Midnight. Uses your real game FOV.
- Step 4: Block outline is now ON by default (it was off, so it looked like it did nothing). New defaults match the video: strong magenta fill on the face you look at plus a thin outline. Change style/colours on the Outline page.
- Step 5: HUD editor (Customize > Edit HUD positions): drag the Profit, Spotify and Auction boxes, resize with - / +, nudge with arrows, Reset. Positions and sizes are saved.
- Step 6: Menu size (Customize > Menu size): 70% / 85% / 100% / 125% / 150% for the menus (main menu and auction menu). Larger sizes are capped so the menu still fits your window.

## v1.5.7: Style page: HUD shapes (Straight, Pixel, Rounded, Bubble, Pill, Chamfer) and 7 HUD fonts (bundled fonts are OFL, see licenses/)

## v1.5.6: bid popup and menu status show "* username  $amount *"

## v1.5.5: amounts format as 1-999, K, M, B, T (no more "1000.00K")

## v1.5.4: COSMIC WIN (bid >= aucCosmicAt, default 500M) and AUCTION WON animations, Test Win / Test Cosmic buttons

## v1.5.3: payments with "$ 150M" (space after the symbol), glyphs, trillions

## v1.5.2: looser "paid you" matching + chat-window scan, faster sky/outline (Config skyCells), crosshair hit indicator

## v1.5.1 changes
- Payments: "X paid you $Y" is now recognised with prefixes/[tags], colour codes and small-caps fonts; the Auction menu shows the last "paid" line it saw (green = counted, orange = not understood).
- Profit: if the sidebar only shows a rounded balance (1.2M) or doesn't move, the profit uses your received payments instead of showing 0.
- Auction: search every item in the game, click its icon, Start Auction shows that item at the top of the screen ("Mine" limits the list to your inventory).
- Sky: drawn in real pixels with an exact horizon edge and a longer terrain scan (still an overlay, not the vanilla sky renderer).
- Block outline: smooth rotated lines and fine fills instead of GUI-pixel squares.
- Inventory: your character preview box is no longer covered by the background image.

## v1.5.11: Purchases count against profit ("You bought X for $Y", "You spent $Y on X", "$Y was deducted"). Add your own wording with purchaseRegex in config/chimismenu.json.

## v1.5.12: Spinning item hologram floats in front of you while an auction runs (and for 6s when you pick an item). Config: aucHolo (on/off), aucHoloSize (tenths, 60 = 6x).

## v1.5.13: Keystrokes HUD (W A S D, Shift, Ctrl, Space, LMB, RMB light up while held; CPS shown in the mouse boxes). New Keys page: master On/Off plus an On/Off for every key and CPS, live preview, move and resize in Edit HUD positions ("Keys"). Empty rows disappear.

## v1.6.3: Chimi Auction screen (item list with search, duration, min bid, amount, Start auction, Sounds / Show in world switches, Options). Auction tab opens it. Floating real-3D spinning item with label and dust. SNIPE NOW alert with red screen flash and emergency siren in the last 10 seconds.
