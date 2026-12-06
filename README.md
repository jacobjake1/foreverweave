<div align="center">

# ✦ Foreverweave
### *Weave your singleplayer worlds together.*

![Minecraft](https://shields.io)
![Mod Loader](https://shields.io)
![Status](https://shields.io)

**Link singleplayer worlds with friends, chat across dimensions, and step through classic Aether Glowstone water portals that shift into vibrant `20w14∞` RGB rifts when dialed with an anvil-renamed item.**

</div>

---

## ✨ Features

### 🌀 Aether × `20w14∞` Rift Portals
* **Classic Ignition:** Build a **4×5 Glowstone portal frame** and right-click the inside with a **Water Bucket** to fill it with shimmering Aether water.
* **Anvil Item Dialing:** Toss any item renamed in an **Anvil** (matching an online friend's username or a server IP) into the water. The portal shifts into that destination's unique **RGB color** and spawns an inward-swirling `20w14∞` particle vortex.
* **Synced Holographic Status:** A floating holographic badge (`✦ → Friend ● Online`) hovers above the frame, synced in real time for both the world host and visiting friends.

### 🌍 Seamless World Hopping & Background Hosting
* **Zero-Interruption Transfers:** Step into a linked Rift to transfer directly into your friend's world while your own world stays active in the background.
* **Traveling Gear Sync:** Your inventory transfers seamlessly with you across worlds, and `/rifthome` (or stepping back through a return Rift) brings you right back to your home portal.
* **Low-Power Sleep Mode:** Use `/riftsleep` while visiting a friend's world to pause heavy ticking in your background host.

### 💬 Live Weave Network & Cross-World Chat
* **Global Tab Overlay:** View online and offline linked friends across separate worlds directly in your **Tab list** (`Weave Network [Active]`).
* **Cross-World Rift Chat & Alerts:** Chat across worlds without needing to be in the same session, and hear live audio chimes when friends unlock advancements or defeat bosses.

### 📖 Chapter Progression
* **Fresh Starts Without Losing History:** Run `/newchapter [name]` to archive your current run's gear into a dedicated stash, reset your spawn for a new adventure, and revisit past chapters anytime with `/chapters`.

### 🛡️ 100% Vanilla Server Compatible
* Built entirely on vanilla block IDs and standard transfer/cookie packets, allowing you to keep Foreverweave installed even when joining unmodded vanilla servers.

---

## 🛠️ How to Build & Dial a Rift Portal

1. **Build the Frame:** Construct a **4×5 Glowstone frame** (leaving a 2×3 interior).
2. **Ignite with Water:** Right-click any inner block of the Glowstone frame with a **Water Bucket**.
3. **Dial a Friend:** Rename any item (e.g., Paper or a Book) in an **Anvil** to your friend's Minecraft username (or `home` for a return portal) and throw it into the water.
4. **Step Through:** Once your friend approves your Rift link, walk into the colored water to enter their world!

---

## ⌨️ Commands

| Command | Description |
| :--- | :--- |
| `/rift add <username>` | Add a friend to your Weave Network list. |
| `/rift invite <username>` | Invite an online friend to connect and visit your world. |
| `/rift visit <username>` | Request or step directly into a friend's world. |
| `/rift dial <target>` | Re-dial the nearest Rift portal to a new friend, IP, or `home`. |
| `/rift remove` | Cleanly dismantle the nearest Rift portal and its frame. |
| `/rifthome` | Return immediately to your own home world. |
| `/riftsleep` | Put your background host into low-resource sleep mode while visiting. |
| `/newchapter [name]` | Stash your current inventory and begin a fresh chapter in your world. |
| `/chapters` | List all archived chapters and their stash coordinates. |

---

## 📦 Installation & Requirements

* **Minecraft:** `26.3`
* **Mod Loader:** Fabric Loader `>=0.20.1`
* **Dependencies:** [Fabric API](https://modrinth.com) (required on both client and host)

1. Download the latest `foreverweave-1.0.0-beta.1.jar` from the [Releases](../../releases) page.
2. Place both **Foreverweave** and **Fabric API** into your `.minecraft/mods` folder.
3. Launch Minecraft `26.3` and open any singleplayer world—your **Rift Bridge** starts automatically!
