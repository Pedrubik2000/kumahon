<div align="center">

<img width="200" height="200" src="./app/src/main/res/drawable/chimahon.png" alt="kumahon icon" />
<h1 align="center">kumahon</h1>

**Raw manga from raw-manga websites and nyaa.si, in one tap.**

[![Latest build](https://img.shields.io/github/v/release/Pedrubik2000/kumahon?include_prereleases&label=Latest%20build&labelColor=27303D&color=0D1111&logo=github&logoColor=FFFFFF&style=flat)](https://github.com/Pedrubik2000/kumahon/releases)

</div>

---

kumahon (熊 bear + 本 book) is a fork of [Chimahon](https://github.com/sohilsayed/chimahon) that lets you download manga from raw-manga websites and [nyaa.si](https://nyaa.si) with one tap.

It needs an [AniList](https://anilist.co) account. A [Real-Debrid](https://real-debrid.com) Premium account is optional: with one a volume is fetched in one tap, without one it comes by hand or as a torrent.

**Not supported:** light novels (at least for now) and mokuro files.

How it works:

- Your AniList manga list is the library. Home, Library and Discover come from it.
- Open a title, tap a volume, and it is fetched through Real-Debrid from the source that has it. Without a Real-Debrid account the same tap offers a download by hand or a torrent.
- Volumes land in plain series folders on the tablet.

The screens are made for tablets, and phones get their own narrow version. Since 1.8 the classic Chimahon screens are gone.

Since 1.4.49 the new screens have their own look: square, no outlines, the Inter typeface and Phosphor icons, in dark
and in light (Settings › Look: follow the phone, dark or light, and one of five colours). Two pictures below
(Stats and "Not found") were taken before that and still show the older, rounder look; the
screens and what they do are the same.

<p align="center">
  <img src="./.github/readme-images/glass/look-dark.jpg" alt="Settings, Look: dark, with the five colours and a live preview" width="49%" />
  <img src="./.github/readme-images/glass/look-light.jpg" alt="Settings, Look: the same screen in light" width="49%" />
</p>

## 🏠 Home and Library

<p align="center">
  <img src="./.github/readme-images/glass/home.jpg" alt="Home: continue reading, then the Reading and Plan to read rows" width="49%" />
  <img src="./.github/readme-images/glass/library.jpg" alt="Library: the whole AniList list with filters and how many volumes are on the tablet" width="49%" />
</p>

- **Home** is your AniList *Reading* and *Plan to read* lists, with "Continue reading" on top.
- **Library** is the whole list. Filter by list, genre, tag or length, or by what is on the tablet. Each cover shows how many volumes you have.
- Progress goes back to AniList by volume as you finish them.
- A **Covers | History** switch on Home shows what you read last, with Resume on each row. Series you are caught up on go to the end of *Reading*.
- Each row has its own order, and Home remembers it: *Reading* by **Most recent** or **Fewest to catch up** ("2 left" under each cover; a title whose next volume is out but in no source yet waits after a *Waiting for a source* line, "Vol. 10 not in sources"); *Plan to read* by **Recently added**, **Shortest first** or **Best rated**.

## 🧭 Discover

<p align="center">
  <img src="./.github/readme-images/glass/discover-pick.jpg" alt="Discover: one pick with the reasons for it" width="32%" />
  <img src="./.github/readme-images/glass/discover-thisorthat.jpg" alt="Discover: this or that" width="32%" />
  <img src="./.github/readme-images/glass/discover-browse.jpg" alt="Discover: browse AniList with a filter sidebar" width="32%" />
</p>

Three ways to find what to read next, based on what you finished:

- **Pick for me**: one title, with the reasons it was picked.
- **This or that**: two titles, keep one, until one is left.
- **Browse**: AniList with a filter sidebar (genres, tags, status, length).

## 📚 Title page and sources

<p align="center">
  <img src="./.github/readme-images/glass/title.jpg" alt="Title page: sources with coverage bars and the volume grid" width="49%" />
  <img src="./.github/readme-images/glass/title-notfound.jpg" alt="Title page: volumes no source could deliver are marked Not found" width="49%" />
</p>

- Every volume cover carries one **state badge** (on the device, read, not found and so on), with one legend. Settings has a *Colour set* choice: Default, Green-red or Ice-amber.
- Every **source** shows which volumes it holds, as a box per volume range; a gap is named (a narrow one shows its range, a wide one "20-24 missing"). Sources so far: X3DL, Excnn, Rawxt, Manga Zone, BsZip, A-Z Manga and Nyaa through Real-Debrid, and Manga Zip for downloads by hand.
- Tap a volume and the app says **what will be added** before anything is fetched. A bigger pack or a torrent is never started without asking.
- When a link is dead, the next source is tried, and the source's bar is corrected.
- A volume no source could deliver is marked **Not found**, with the reason above the grid.
- Covers of volumes you have not read can be blurred.
- **Volumes read on AniList** can be set right on the title page: tap *On AniList: Vol. N*, then use the slider or − / +. It saves when you let go, and it can go down to fix a mistake.
- **Select** on the title page deletes the files of volumes you have already read (up to your AniList count), to free space.

## 📅 Releases

<p align="center">
  <img src="./.github/readme-images/glass/releases.jpg" alt="Releases: a timeline of new and announced volumes of the manga you are reading" width="49%" />
  <img src="./.github/readme-images/glass/releases-bell.jpg" alt="Releases: the bell of a title with watch, auto-fetch and the Japanese search title" width="49%" />
</p>

- **Releases** on the rail is a timeline of the newest volume of every manga on your AniList *Reading* list: out in the last 90 days, or announced. If you are behind, the row says how many volumes.
- Dates come from the Japanese publishers' catalogue ([books.or.jp](https://www.books.or.jp)), the National Diet Library and Kodansha's calendar; the sources' coverage says when a volume can be fetched. It checks every day around 09:00 on Wi-Fi, or when you tap *Check now*.
- **Notifications**: *out today*, *on &lt;source&gt;* with a Fetch button, and date changes (quietly).
- **Auto-fetch** (per title, on by default when you are up to date): the next volume is fetched by itself on Wi-Fi, with more than 5 GB free, at most 3 a day. After 3 failed tries it goes to *Needs attention*.

## 📖 Reader, statistics and backup

<p align="center">
  <img src="./.github/readme-images/glass/reader.jpg" alt="Reader: the top bar with volume, page layout and OCR, and the page bar at the bottom" width="49%" />
  <img src="./.github/readme-images/glass/settings-backup.jpg" alt="Settings: backup and restore at the top of Library and storage" width="49%" />
</p>

<p align="center">
  <img src="./.github/readme-images/glass/stats.jpg" alt="Stats: reading time, characters read, speed, streak and new cards, the reading time of the last 7 days, goals and titles" width="60%" />
</p>

- **Reader**: a top bar (volume, single / double pages, OCR, page bookmark) and a slim page bar that says where you are. Settings, statistics, volumes and the long-press menu open in a side panel.
- **Sharper pages** (reader settings › Sharper, off by default): small, blurry pages (up to 800 pixels wide, or 1000 / 1200 if you choose) are redrawn at twice their size on the device's graphics chip while you read, starting with the page you are on. A page shows at once and its sharp version takes its place about 5 seconds later (longer for larger pages); the next pages are prepared ahead and kept. It works only while kumahon is in front and the device is cool, and it uses battery. It waits 2 seconds after every touch, so menus and the dictionary popup stay smooth. **Sharpen this volume now** redraws every page from the one you are on to the end of the volume, large pages too. **A PC does the work**: with the address and code of [kumahon-sharpen](https://github.com/Pedrubik2000/kumahon-sharpen) running on your own PC, pages of any width are sent there instead (about 4 seconds for a page that takes 16-19 on a tablet). One row chooses the model: Best (Real-CUGAN), Fast (waifu2x) or, with a PC, NomosUni (keeps dot patterns, as fast as Best). **Compare on this page** (reader settings › Sharper) makes every model's version of the page you are on and shows them beside it: zoom on a bubble, hold the page to see the original, then **Use** the one you like.
- **Stats** on the tablet rail: reading time, characters read, speed, streak and cards mined, by day, week, month, year or all time.
- **Backup** in Settings › Library and storage: back up now, restore, how often and where.

## 📱 Phones, torrents and downloads by hand

<p align="center">
  <img src="./.github/readme-images/glass/phone-library.jpg" alt="Phone: the Library with how many volumes of each title are on the device" width="24%" />
  <img src="./.github/readme-images/glass/phone-title.jpg" alt="Phone: a title page with its volume grid" width="24%" />
  <img src="./.github/readme-images/glass/by-hand.jpg" alt="Download by hand: which file of which source has the volume, the quick hoster suggested first" width="24%" />
  <img src="./.github/readme-images/glass/torrent.jpg" alt="Download as a torrent: the torrents that hold the volume, with their size and how many people share them" width="24%" />
</p>

- **Phones**: Home, Discover, Library, title pages and Settings are made for phones; Downloads is the tablet one made narrow. Settings › Appearance switches it off.
- **Download by hand**, without Real-Debrid: the app lists which file of which source holds the volume, opens the hoster's page in your browser, and imports the file you downloaded. A hoster that is quick without an account is suggested first, and dead links are checked before you wait for nothing.
- **Torrents on the device**, without Real-Debrid: a Nyaa torrent is downloaded by the app's own engine. Before it starts, the app opens the torrent and shows what it will download and how big it is, and only the files of the volumes you asked for are fetched. The people sharing a torrent can see your IP address while it runs; the app says so first.
- A file that holds **chapters instead of volumes** is refused and nothing is added. Files whose name suggests that are flagged and offered last.

## ⬇️ Downloads and problems

<p align="center">
  <img src="./.github/readme-images/glass/downloads.jpg" alt="Downloads: one row per title with its volume bar" width="49%" />
  <img src="./.github/readme-images/glass/attention.jpg" alt="Needs attention: an alert button on the rail and one card per problem" width="49%" />
</p>

- **Downloads**: one row per title with its volume bar, what each job delivered, and the space used on the tablet.
- **Needs attention**: a button appears on the rail when something needs you (a rejected Real-Debrid key, volumes that were not found, AniList unreachable). Each card carries its fix. Reading is never interrupted.

## 🚀 Setup and dictionaries

<p align="center">
  <img src="./.github/readme-images/glass/setup-anilist.jpg" alt="First-run setup, one step per screen" width="49%" />
  <img src="./.github/readme-images/glass/settings-dictionaries.jpg" alt="Settings: the usual dictionaries to download" width="49%" />
</p>

- **First-run setup**, one step per screen: AniList, a Real-Debrid key (optional, checked on the spot), the storage folder, notifications, a dictionary, then *Word colouring* and *Known words* as two separate steps. Phones get the same steps in one column.
- **Usual dictionaries** in one tap: Jitendex, JMnedict and KANJIDIC, kept up to date, next to any Yomitan dictionary you import yourself.

## 🃏 Review

- Tap **+** on a word you look up and it becomes a flashcard inside the app, with the sentence it came from. Anki is not needed (if Anki is set up, the card goes there too).
- **Review** on the rail shows how many cards are due. Cards are scheduled with FSRS-6; Undo takes back the last answer.
- The **lookup popup** has a thumb bar at the bottom: pitch accent, the rating buttons (Again, Hard, Good, Easy) for a word that has a card, else *Mark known* and **+ Add**. Since 1.9.4 it has the app's square look: words you look up inside it open as tabs along the top, and part-of-speech tags are a quiet line above the meaning.
- **Two-tap mining**: tap a word, tap **+ Add**. The button says *Added · Undo* at once and the card is written behind, one at a time; a failure says *Not added · Retry*. Other readings and other kanji of the same kana show as folded rows, and the button names the word it adds. A word with no dictionary entry shows *No results* and cannot be added; a lone particle (は, を, って) opens no card.
- **Quick word card** (on by default; Settings › Dictionary): a tap on a word first shows a small card with the reading, pitch, frequency, your card's state, three meanings of the first dictionary and the same buttons, in about a tenth of a second. Tap the card or "N more" for the full popup with every dictionary.
- **Audio** on the Review screen: tap the word or the sentence, or use the big *Word* and *Sentence* buttons. *Sound* is auto, tap or off. Sentences (and words without a recording) are read by the phone's Japanese voice (Android text-to-speech). Word recordings come from your Yomitan *Local Audio* android.db and a built-in JapanesePod101 source; the app tells you when it lost access to android.db. None of this needs kumapie.

## 🎨 Word colours and faces

- **Word colours** on the page (Settings › Mining › *Colour words*): red new, green due, blue mined, known words plain. kumahon splits the text itself (a one-time 80 MB dictionary download, Wi-Fi only).
- **Known words** come in layers: the most frequent words (1k to 50k, from Jiten's frequency list), words you mark known, and, if you use [kumapie](https://github.com/Pedrubik2000/kumapie-tv), the words and cards it knows; optionally the words of your Anki Mined deck in kuma3 or AnkiDroid on the same device (known when a card is stable for 1 to 30 days, your choice). The page menu counts the new, due and mined words on the pages you see.
- **Sync with kumapie** (optional): pair with kumapie on the same network and only your reviews (rating events) and which words have a card go both ways. Mined cards (text, audio, images) stay in the app that made them. It syncs after each rating or mining, every 15 minutes and on start.
- **Character faces**: a character's picture before their name, from a character dictionary kumahon builds from AniList for the works you read (no spoilers).

## 📥 Download

Builds are on the [Releases](https://github.com/Pedrubik2000/kumahon/releases) page: arm64 for tablets and phones, armeabi-v7a for older devices and TVs. The app installs as "kumahon", next to the original Chimahon.

You need an Android tablet or phone (Android 8.0 or higher) and an AniList account. A Real-Debrid Premium account is optional.

## 📖 What it keeps from Chimahon

The manga side of the original is still here: tap a word on a page to look it up (OCR), Yomitan dictionaries with pitch accent, and Anki card mining. The two-finger tap that toggles OCR is off by default (reader settings turn it on). See the [original README](https://github.com/sohilsayed/chimahon#readme) for those.

Since 1.8 kumahon is trimmed to what it is for: the anime player, the classic screens, trackers other than AniList, widgets, reading modes other than right-to-left pages, and every app language except English and Spanish are gone; since 1.8.6 also the novel reader, the E-Hentai and MangaDex sources, source migration, SyncYomi sync, Discord status and recommendations; since 1.8.7 also mokuro files and merged manga; since 1.8.8 also extensions, the E-Hentai leftovers, category editing and page previews (the built-in sources stay); since 1.8.9 also the old title page and source browsing: kumahon is for titles on your AniList list; since 1.9.1 also the old library screen and all colour themes except Default, Monet and Custom; since 1.9.2 also sort tags, the old setup wizard and the debug pages. For novels, use the original Chimahon. Light novels on your AniList list are hidden in the new screens. For novels or mokuro, use the original Chimahon.

## 🤝 Credits

kumahon is built on other people's work. Each project keeps its own licence.

Code:

- [Chimahon](https://github.com/sohilsayed/chimahon) by sohilsayed (GPL-3.0), the app kumahon is a fork of. Questions about anything outside the tablet look belong there.
- [Mihon](https://github.com/mihonapp/mihon) (Apache-2.0) and [Komikku](https://github.com/komikku-app/komikku) (Apache-2.0), the apps under Chimahon.
- [Hachidori](https://github.com/Pedrubik2000/hachidori) (GPL-3.0), the dictionary popup on the PC. It is a fork of [Yomitan](https://github.com/yomidevs/yomitan) (GPL-3.0), which also shaped the language processing on the tablet.
- [hoshidicts](https://github.com/Manhhao/hoshidicts/) (GPL-3.0), the native dictionary engine.
- [KumaHub](https://github.com/Pedrubik2000/KumaHub) (GPL-3.0), the cards, sync and word splitter kumahon shares with kumapie.
- [owocr](https://github.com/AuroraWright/owocr) (GPL-3.0), the base for the OCR merge and reconstruction logic.
- The Hayai OCR engine code comes from [chimahon-fold8](https://github.com/steindekker/chimahon-fold8) (GPL-3.0). It feeds page crops to the Hayai model through [ONNX Runtime](https://github.com/microsoft/onnxruntime) (MIT).
- [Sudachi](https://github.com/WorksApplications/Sudachi) and SudachiDict (Apache-2.0) split Japanese into words for word colouring, with a port of [Jiten](https://github.com/Sirush/Jiten)'s parser (Apache-2.0) and [JL](https://github.com/rampaa/JL)'s deconjugation rules (Apache-2.0), the same as kumapie.
- [Japanese Character Name Dictionary](https://github.com/bee-san/Japanese_Character_Name_Dictionary) by Autumn (Bee) (MIT), ported to Kotlin for character faces. See `kumahon-core/.../chardict/NOTICE.md`.
- [ncnn](https://github.com/Tencent/ncnn) (BSD-3-Clause) runs the Sharper pages models, with tiling after [realcugan-ncnn-vulkan](https://github.com/nihui/realcugan-ncnn-vulkan) (MIT). The idea of upscaling inside the reader comes from [mihon_img_upscale](https://github.com/HaoweiLi97/mihon_img_upscale).
- The Windows app also ships JCEF and Chromium, libarchive, the Inter font, Phosphor icons and other libraries. The full list with licences is in [THIRD-PARTY.md](desktop/appResources/common/THIRD-PARTY.md).

Models:

- [Real-CUGAN](https://github.com/bilibili/ailab/tree/main/Real-CUGAN) (MIT), the Real-CUGAN clean model of Sharper pages.
- [waifu2x](https://github.com/nagadomi/waifu2x) (MIT), the waifu2x model.
- [MangaJaNai and IllustrationJaNai](https://github.com/the-database/MangaJaNai) by the-database (CC BY-NC-SA 4.0). They are not part of kumahon. They run only in [kumahon-sharpen](https://github.com/Pedrubik2000/kumahon-sharpen) on your own PC, from files you put there.
- [Hayai OCR v2.7 Supernova](https://huggingface.co/JustANormalTinkerer/hayai-ocr-v2.7-supernova) by JustANormalTinkerer (Apache-2.0), the model behind Better text. kumahon does not ship it. The tablet downloads the [ONNX version](https://huggingface.co/JustANormalTinkerer/hayai-ocr-v2.7-supernova-onnx) when you ask, and kumahon-sharpen reads it from its own folder.

Data and services:

- [Jitendex](https://jitendex.org) (CC BY-SA 4.0) and the [EDRDG](https://www.edrdg.org/edrdg/licence.html) files JMnedict and KANJIDIC (CC BY-SA 4.0), the dictionaries offered for download.
- [AniList](https://anilist.co): your list, titles, covers and character data come from its API, under its terms of use.
- Google Lens: when OCR runs through Google Lens, page images go to Google. kumahon is not made or endorsed by Google.
- [Real-Debrid](https://real-debrid.com): downloads, with your own account.

Name: [Machita Chima (町田ちま)](https://www.youtube.com/channel/UCo7TRj3cS-f_1D9ZDmuTsjw) inspired the name of Chimahon.

### License

This project is licensed under the **GNU General Public License v3.0**. See [LICENSE](./LICENSE) for details.
