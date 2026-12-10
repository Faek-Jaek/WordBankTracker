# WordBankTracker

A client-side Fabric mod for [CivMC](https://civmc.net) that keeps a record of every Wordbank recipe you discover, shows which known recipes match what's in your Wordbank chest, and (optionally) backs everything up to your own Google Sheet.

- **Auto-capture:** every time a Wordbank run finishes, the recipe is saved with its name, color and ingredients.
- **Exact items:** player heads, secure notes, printing plates and anything else with a name or lore are recorded *exactly*, because different heads or notes give different Wordbank results. Paper is stored as `Paper (lore: …)`; heads as `Player Head (Flower Basket)`.
- **Live matching:** open your Wordbank chest and a panel beside it shows which known recipes the contents match, what's missing, and which loadouts would be wasted.
- **Your data stays yours:** recipes are saved locally as JSON and Excel, and only ever uploaded to a Google Sheet *you* own.
- **CivMC only:** the mod does nothing on other servers.

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/) for **Minecraft 1.21.11** and drop [Fabric API](https://modrinth.com/mod/fabric-api) into your `mods` folder.
2. Download `wordbanktracker-x.y.z.jar` from [Releases](https://github.com/Faek-Jaek/WordBankTracker/releases) and put it in your `mods` folder.
3. Launch the game and join CivMC.

## First-time setup

1. Stand at your Research Station, look at its chest, and press **`;`** (rebindable under Controls > Miscellaneous). That chest is now your tracked Wordbank chest.
2. If you haven't linked a Google Sheet, a setup screen opens. Either follow it (about 3 minutes) or click **Skip** to keep everything local.
3. Open the chest at least once before each Wordbank run. The mod remembers the exact items you loaded and attaches them to the recipe when the run completes.

### Linking a Google Sheet

The setup screen walks you through this; you can reopen it any time with `/wordbank setup`.

1. **Open Google Sheets** creates a new blank sheet.
2. In the sheet, go to **Extensions > Apps Script** and delete the sample code.
3. Click **Copy Script** in game, paste it into the editor, and press **Save**.
4. Click **Deploy > New deployment**, click the gear, and choose **Web app**:
   - Execute as: **Me**
   - Who has access: **Anyone**
5. Click **Deploy** and approve the permissions. Google shows an "unverified app" warning because the script is your own; choose **Advanced > Go to (project name)**.
6. Copy the **Web app URL** (ends in `/exec`), paste it into the game, and click **Test & Save**.

Your sheet now refreshes every time you discover a recipe, and you can share or chart it however you like.

## Security

- **Why "Anyone" access?** It lets the mod send data without logging into Google. The script still rejects any request that doesn't carry your **private 64-character key**, which is generated on your computer and inserted into the script by **Copy Script**. Don't share the script after pasting it, and don't share `config/wordbanktracker.json`.
- **Only your sheet:** the mod only accepts `https://script.google.com/macros/s/…/exec` URLs, so it can't be pointed at any other server. The script can only edit the spreadsheet it's attached to.
- **No formulas:** cell values that start with `=`, `+`, `-` or `@` are stored as plain text, so recipe names can't run formulas in your sheet.
- **Never logged:** your sheet URL and key are never written to logs or chat.
- **Your username:** to leave your Minecraft username out of the "Discovered By" column, set `"includeUsernameInSheet": false` in `config/wordbanktracker.json`.
- **Leaked key?** Delete the deployment (**Deploy > Manage deployments**), clear `sheetToken` in the config, and run `/wordbank setup` again. That creates a new key and URL.

## Commands

| Command | What it does |
|---|---|
| `/wordbank setup` | Open the Google Sheet setup screen |
| `/wordbank sync` | Upload all recipes to your sheet now |
| `/wordbank listrecipes` | List known recipes |
| `/wordbank addrecipe "Name" #RRGGBB item:count …` | Add a recipe by hand |
| `/wordbank removerecipe "Name"` | Delete a recipe |
| `/wordbank setcolor "Name" #RRGGBB` | Fix a recipe's color |
| `/wordbank parsehistory` | Import recipes from your old chat logs (ingredients only, no item details) |
| `/wordbank export` | Rewrite the Excel file |
| `/wordbank setsheet <url>` / `clearsheet` | Link or unlink a sheet without the setup screen |

Files live in your instance's `config/` folder: `wordbanktracker_recipes.json`, `wordbanktracker_recipes.xlsx`, and `wordbanktracker.json` (settings).

## Overlay legend

| Mark | Meaning |
|---|---|
| ✓ green | You have exactly the right amount |
| ● yellow | You have some, but not enough |
| ✗ red | Missing |
| `?` | The recipe was imported without item details, so a named/lored item might not be the right one |

Recipes where you have *too many* of something are hidden; they'd produce a different result.

## Building from source

```sh
./gradlew build    # output: build/libs/wordbanktracker-<version>.jar
```

Requires JDK 21. Tagging a commit `vX.Y.Z` builds and publishes a GitHub release automatically.

## License

MIT
