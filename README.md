<p align="center">
  <img src="radiantshop.png" width="320" alt="radiantshop logo">
</p>

# RadiantShop

Economy, server shop, auction house and buy orders for **Paper 1.21 – 26.x** (Java 21), part of the Radiant suite.
Everything is configurable in YAML or in the game, and items of Oraxen and RadiantItems work in every module.
GUIs and messages use a teal palette (`#2DD4BF` / `#14B8A6` / `#99F6E4`), built with MiniMessage.

| Module | File | Summary |
|---|---|---|
| Economy | `config.yml → economy` | Own currency registered in Vault, or the economy that you already use. `/balance`, `/pay`, `/baltop`, `/eco` and a log of every movement |
| Shop | `shop/categories/<id>.yml` | 11 categories and about 440 items with balanced prices. Your own categories, items, commands, rotation and permissions |
| Sell only | `shop/worth.yml` | Price of items that the shop buys but doesn't sell |
| Prices | `config.yml → shop` | Dynamic prices within limits, daily offers and protection against money loops |
| Auctions | `config.yml → auctions` | Fixed price or bids, listing fee, tax, duration, search and filters, history |
| Orders | `config.yml → orders` | "I buy 500 diamonds at $90 each": paid in advance and filled little by little by anyone |
| Mailbox | `/ah collect` | Everything that didn't fit or arrived while you were away |

## Installation
1. Build it (see below) or take `target/RadiantShop-1.0.0.jar`, drop it into `plugins/` and start the server.
2. Choose the economy in `economy.mode` (needs a restart):

| Mode | Behaviour |
|---|---|
| `AUTO` (default) | Uses the economy that is already in Vault. With none, its own |
| `INTERNAL` | Always its own, registered in Vault (`vault-priority`) for the rest of the plugins |
| `VAULT` | Always another plugin's |

**Moving from another economy:** set `INTERNAL`, restart with both plugins installed, run `/rshop admin import confirm`, and
then you can remove the old one. With its own economy, RadiantShop also takes over `/balance`, `/pay`, `/baltop` and
`/eco` (`economy.replace-commands`), because the commands of the other plugin would move money that nobody uses.
Once it is decided, set the mode explicitly instead of leaving `AUTO`.

Optional plugins: Vault, PlaceholderAPI, Oraxen, RadiantItems, RadiantGens. ItemsAdder and Nexo only as a last resort.
`/sell` is not registered, since RadiantGens uses it.

## The shop
Copy any file of `shop/categories/` to create a category, or do it in `/rshop admin`. `blocks.yml` documents every key.

```yaml
name: "<gradient:#2DD4BF:#FBBF24><bold>Gems</bold></gradient>"
icon: "oraxen:ruby"
order: 5
permission: ""
rotation: {slots: 7, every: 24h}        # optional: only 7 items at a time
items:
  DIAMOND: {buy: 400, sell: 100}
  "oraxen:ruby": {buy: 900, sell: 200, volume: 300}
  "radiantitems:amber_leggings": {buy: 9000, dynamic: false}
  vip_day:
    item: {item: NETHER_STAR, name: "<gold>VIP for a day"}
    buy: 5000
    commands: ["lp user %player% parent addtemp vip 1d"]
```
No `buy` = the shop only buys it from players. No `sell` = it only sells it. Entries with commands are sold one at a time,
unless a command uses `%amount%` (then it runs once with the amount bought).

**Item ids are looked up in this order:** `oraxen:<id>` → `radiantitems:<id>` → `radiantgens:<tier>` → `itemsadder:` / `nexo:` →
vanilla. A custom item is recognised by the id its plugin stores, so an Oraxen ruby made of paper is never sold as paper.
The shop and the orders only take it as new: damaged, enchanted or with uses spent, it stays with the player.
If an item doesn't exist (yet), it is hidden and reported; the rest of the category keeps working, and it comes back when
Oraxen reloads.

### Balance
- The default prices come from the vanilla recipes: a crafted item is worth its materials plus a small margin, and the shop
  pays about 25 % of the price (never more than 40 % of the cheapest way to get the item).
- **Loop guard:** on start and after every price change the plugin goes through all the recipes of the server (crafting,
  furnaces, stonecutter), with the worst case of dynamic prices and offers. If anything could be made for less than
  the shop would pay, its sell price is limited. `/rshop admin audit` explains which one and why.
- **Dynamic prices** move with what the players buy and sell, always between `min` and `max`, and go back by themselves
  (`half-life`).

## Auctions and orders
- `/ah sell <price> [amount] [duration]` for a fixed price, `/ah bid <starting bid> [amount] [duration]` for bids. The money of
  a bid is held, and returned at once when somebody goes higher. A last-minute bid extends the auction.
- `/orders create <amount> <price each> [item]`. The total is paid in advance and held. Anyone who has the item can deliver
  part of it. If the order is cancelled or expires, the money left is returned.
- More slots with `radiantshop.auctions.<n>`.

## Commands

| Command | Who | Description |
|---|---|---|
| `/balance [player]`, `/pay <player> <amount>`, `/baltop [page]` | everyone | Economy (`1.5k`, `2m` are accepted) |
| `/eco give\|take\|set\|reset <player> <amount>` | `radiantshop.eco` | Change a balance |
| `/shop [category]` | everyone | Shop |
| `/shop sell hand\|all`, `/shop worth`, `/shop search <text>` | everyone | Sell, price of the item in hand, search |
| `/ah` | everyone | Auctions |
| `/ah sell\|bid …`, `mine`, `search <text>`, `history`, `collect` | everyone | Create, yours, search, history, mailbox |
| `/orders`, `/orders create …`, `mine`, `collect` | everyone | Orders |
| `/rshop admin` | `radiantshop.admin` | Panel: categories, items, players and logs, auctions, orders |
| `/rshop admin player <player>` | admin | Balance and movements |
| `/rshop admin audit\|resetprices\|import\|reload` | admin | Look for loops, reset the dynamic prices, import, reload |

Aliases: `/bal`, `/money`, `/tienda`, `/subastas`, `/pedidos`; `/market` and `/mercado` for `/rshop`.

## Permissions
`radiantshop.use`, `.pay`, `.shop`, `.auctions`, `.orders`, `.balance.others` (everyone); `radiantshop.eco` and
`radiantshop.admin` (op); `radiantshop.auctions.<n>`, `radiantshop.auctions.unlimited`, `radiantshop.orders.unlimited`.

## PlaceholderAPI (`%radiantshop_…%`)

| Placeholder | Value |
|---|---|
| `balance`, `balance_raw`, `balance_short`, `position` | Your balance and ranking position |
| `top_name_<n>`, `top_balance_<n>` | Ranking |
| `auctions`, `auctions_own`, `orders`, `orders_own`, `mailbox` | Counters |
| `buy_<item>`, `sell_<item>`, `trend_<item>` | Current prices |

## API
`RadiantShopApi.get()`: `balance(...)`, `change(...)`, `sellPrice(...)`, `sellAll(...)`. `ShopTradeEvent` is cancellable and
fires before every trade.

## Data safety
- Money is stored in whole cents, so nothing is lost to rounding. Each transfer locks the accounts involved, and can never
  leave a negative balance.
- The money and the item of an auction or an order change in **one database transaction**. The item goes to the mailbox in
  that same transaction, and from there to the inventory.
- An auction is taken out of the list before it is paid: with two buyers at once, only one gets it and only one pays.
- Items are stored with a SHA-256 hash. If a row is damaged, it is kept but not published.
- If the disk fails, trading is paused and the pending writes are kept and tried again.
- After each trade the inventory is saved too (`safety.save-player-after-trade`).
- With an external economy (`VAULT`), the money is in the other plugin: a payment that fails halfway is undone, but a server
  crash between both saves can't be covered. The own economy doesn't have that gap.

## Version check & updates
`.last-version` stores the last version that ran; the console prints the first install, `old -> new` or a **DOWNGRADE**
warning. `update-checker` (async, 5 s timeout, `github` or `spigot`) only notifies, it never downloads anything.

## Building
```bash
./build-local.sh       # Maven if available, otherwise javac against ~/.m2 → target/RadiantShop-1.0.0.jar
./validate-yaml.sh     # offline check of every .yml, prices, items and the keys used in the code (run build-local.sh first)
```

## License
MIT. See [LICENSE](LICENSE).
