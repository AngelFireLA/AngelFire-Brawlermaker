# AngelFire's Brawler Maker

Create your own Brawl Stars brawlers by filling in simple values, and get a game you can install and play. No modding knowledge needed.

Works on **Windows** and **Android**, and there's an untested version for **Linux**.

## Get it

Download the latest version from the [releases page](https://github.com/AngelFireLA/AngelFire-Brawlermaker/releases/latest):

- **Windows:** run the `.msi`, or unzip the portable version and open `Brawler Maker.exe`. You don't need Java.
- **Android 8 or newer:** open the `.apk` and allow the installation.
- **Linux (64-bit PC, untested):** install Java 17 or newer, unpack the `.tar.gz` and run `./brawler-maker.sh` in it.

## How it works

1. **Download the base game.** The app fetches Brawl Stars v29 Offline (made by S.B) for you, once. You can also use your own v29 APK.
2. **Create a brawler.** Pick a model, a portrait, and an attack and super to start from, then change the numbers.
3. **Build the game.** You get a signed APK with all your brawlers in it, ready to install.

Brawlers are saved in the app, so you can edit them later, put several in one game, or share them as `.brawler` files.

### Star powers and gadgets

In the **Powers** step a brawler can get two star powers and two gadgets from the game, with your own numbers, names and descriptions. The question marks explain what each number does. Some of them only do something with the right attack or super, like the ones for turrets, and the app tells you which.

### Attacks

The attacks of bosses, like the Boss Bot and the Mega Monster, are under **Bosses** when you choose how an attack works.

With the **Projectile maker** (experimental) you can change a projectile: speed, size, homing, bouncing, slow, stun, poison, knockback, life steal and more. It can also do something where it lands, like exploding, burning, healing, pulling enemies in or growing bushes. It keeps the look of the projectile you chose. A game has room for 512 projectiles, and v29 already has 266.

**Charging the super**, in the **Super** step, decides how fast hits charge it. Set **From the super** to 0 for a strong super that doesn't recharge itself.

### Your own 3D models

In the **Look** step you can import any `.glb` file, for example from Blender. The app resizes it, puts it on the ground and shows how it will look.

- Animations named Idle, Walk, Attack, Super, Pushed, Win and Lose are used. The app makes up the missing ones, so models without bones work too. If one looks wrong on your model, like a tank that waddles, turn it off under **Animations**.
- Export with the textures included and without compression.
- The limits are 65,535 points and 253 bones. The app warns you about anything else that might not look right.

The ball, mine carts, safe and boxes from the game can be used as models too.

Brawlers that came after v29 are an optional download, under **Newer brawlers** when you choose a model. They only change the look: attacks and sounds still come from v29.

For the icon in the menus, use one from the game, import a picture, or make one from the 3D model. Your own icons need a full v29 game, not just its CSV files.

### Other versions (advanced)

You can also make brawlers for **v14**. On the home screen, open **Advanced** and choose your own v14 APK (one that isn't encrypted), or a ZIP of its `csv_logic` and `localization` folders. With a ZIP you get the changed files back instead of an APK.

This is experimental: the files are checked against v14's own, but haven't been tried in the game yet. Other old versions that store skins the same way may work too.

## Good to know

- If a game you built crashes, open it again. It then saves a `BrawlStars-crash-...txt` log in Downloads that you can send on Discord. (`gamelog` has the code that does this, and `gamelog/build.sh` compiles it.)
- Brawl Stars v29 is a **32-bit game**. Some recent phones (such as the Pixel 7 and later) only run 64-bit apps and can't play it.
- If Android says the game conflicts with another package, uninstall your current v29 Offline first. Games built with Brawler Maker update each other.
- Windows may show a SmartScreen warning because the app isn't signed with a paid certificate. The full source code is here if you want to check it or build it yourself.
- The official Brawl Stars APK won't work as a base, because its files are encrypted.

## Community

Suggestions, bugs and help: [Discord](https://discord.gg/B3bKcEvWEA). There is also a [YouTube channel](https://www.youtube.com/channel/UCqe_saetEaDRMExYE-y-7Gw).

## Building from source

You need JDK 21 and, for the Android app, the Android SDK (Android Studio installs it).

| Command | Result |
|---|---|
| `gradlew :desktop:run` | Runs the Windows app |
| `gradlew :desktop:packageReleaseMsi` | Windows installer |
| `gradlew :desktop:createReleaseDistributable` | Portable Windows app |
| `gradlew :desktop:packageLinux` | Linux version, which can be made on any system |
| `gradlew :android:assembleRelease` | Android APK |
| `gradlew :core:test :desktop:test -PtestApk=path/to/v29.apk` | All tests, including ones that build a real game. Add `-PtestV14=path/to/V14.zip` for the v14 ones, and `-PtestModels=folder` to import and draw every `.glb` in a folder, and `-PtestPack=newer-brawlers.zip` for the download of newer brawlers |

To sign Android releases with your own key, add a `keystore.properties` file with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Without it, the debug key is used.

| Folder | Contents |
|---|---|
| `core` | Reading the game, creating brawlers, building and signing the APK |
| `ui` | All screens, shared by both apps |
| `desktop`, `android` | What is specific to each system |
| `legacy` | The original Python version (up to 2.2.2) |

## Credits

This material is unofficial and is not endorsed by Supercell. For more information see [Supercell's Fan Content Policy](https://www.supercell.com/fan-content-policy). Brawl Stars artwork belongs to Supercell.

The code is under the [MIT license](LICENSE.txt). The Lilita One font is under the SIL Open Font License.

---

### Note (English) :
**English Version:**

Hello there ! If you're interested in this project or any of my other projects, please read this message :

I'm here to invite you to AngelFire's Stuff, my personal Discord server. Here I will share all kinds of projects I'm working on, may it be programming, statistics (I love numbers, graphs, sheets, etc.), and some writing projects (so get ready to read !). If you enjoy devlogs or just following how projects develop, you'll find plenty to explore here. You can choose which topics interest you and pick roles to receive notifications or access channels—nothing is forced upon you !

Our community is bilingual, welcoming both English and French speakers. I do my best to post every important message in both languages, though sometimes there might be a slight delay. Even if my projects don't catch your interest, you're more than welcome to share your own work, get feedback, or just chat with others who share your passions, the goal is to bring together people who share the same passions !

In the server, you'll find many categories like important information, general chatting, and specific categories for code, stats, and writing projects. There are also channels for introducing yourself, sharing your own projects, suggesting new ideas for the server and for me to post personal updates. It's a discord for mature and chill individuals who enjoy similar interests, in the goal of making a united and friendly community.

Looking forward to seeing you there, even if it's just to take a quick look !

https://discord.gg/pzd7dJS72t

---

### Note (Français)
Salut toi ! Si tu es intéressé par ce projet ou n'importe quel autre de mes projets, je te conseille de lire ce message :

Je suis ravi de t'inviter dans AngelFire's Stuff, mon serveur Discord personnel. Ici, je partage tout type de projets sur lesquels je travaille—programmation, statistiques (j'adore les chiffres, les graphiques, les tableaux, etc.), et des projets d'écriture (alors prépare-toi à bien lire !). Si tu aimes les devlogs, ou juste suivre comment les projets évoluent, tu trouveras plein de choses à explorer ici. Tu peux choisir les sujets qui t'intéressent et sélectionner les rôles pour recevoir des notifications ou accéder à certains salons—rien n'est forcé !

Cette communauté est bilingue, accueillant à la fois les anglophones et les francophones. Je fais de mon mieux pour publier les messages importants dans les deux langues, même si parfois il peut y avoir un peu de délai ou des mots laissés en anglais lorsqu'ils sont transparents. Et même si mes projets ne t'intéressent pas, tu es plus que bienvenu de partager tes propres projets, obtenir des retours ou simplement discuter avec d'autres passionnés comme toi. Le but est de rassembler des personnes ayant des intérêts similaires !

Sur le serveur, tu trouveras des catégories pour des informations importantes, des discussions générales, et des catégories spécifiques pour les projets de programmation, de stats, et d'écriture. Il y a aussi des salons pour te présenter, partager tes propres projets, suggérer de nouvelles idées pour le serveur et suivre des actualités sur ma vie. C'est un discord pour des personnes chills et matures qui ont des intérêts similaires, dans le but de faire une communauté unie et conviviale.

Au plaisir de te voir bientôt !

https://discord.gg/pzd7dJS72t
