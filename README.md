# surf-imp

Secret Santa ("Wichteln") for the network. Players talk to the imp NPC, pack a gift for another player and
choose whether their name is shown. From the collect date on, recipients are told about their gifts, collect
them as a gift package at the imp NPC and unwrap it with a right click.

## How it works for players

Clicking the imp NPC opens a menu:

- **New gift** – enter the recipient's name (they must have played on this server before), whether the gift is
  anonymous and, if you like, a message. An editor opens: put up to 35 stacks into the framed field, toggle *Anonymous* if you
  like and click *Send* twice. *Cancel* or closing the editor gives the items back.
- **Random player** – only if enabled: like a new gift, but the imp draws an active player. You learn who it is
  after sending.
- **My gifts** – every gift you sent. For an open gift you can edit the message or the contents (closing the
  editor saves it, an emptied gift is withdrawn) or withdraw it (items come back). Stored stacks cannot be
  moved out of the editor: a click marks them for removal and they come back once the gift is saved. Once collected, a gift can no longer be changed.
- **Collect gifts** – from the collect date on: the gifts waiting for you, one click hands you the gift
  package (a Nexo item). Right-click it to unwrap the items and, if the sender wrote a message, a book with it.

The message has up to 500 characters. The book starts with a title page naming sender and recipient; an
anonymous sender stays hidden on the package and in the book.

A package is bound to its recipient's UUID; nobody else can unwrap it. It holds no items itself and
is handed out only once: a lost package is gone, together with its contents.

From the optional end date on, no new gifts can be created and existing ones no longer edited; an editor
that is still open then gives added items back and leaves the gift as it was, unless the sender emptied it: then it is withdrawn. Recipients can still collect; until they do, senders can take a gift back under *My gifts* and get the items.

Each player can give every other player exactly one gift. When the collect date is reached, online
recipients get a message ("You received a Secret Santa gift – from X / from an anonymous imp"); everyone
else gets it on join. Senders on the same server are told when their gift was collected.

## Modules

| Module | Purpose |
|---|---|
| `surf-imp-api` | Data types and result types shared by everything |
| `surf-imp-core` | RPC service interfaces (`GiftRpcService`, `ScheduleRpcService`) |
| `surf-imp-core-client` | RabbitMQ client and RPC proxies used by the plugin |
| `surf-imp-microservice` | Owns the database and answers the RPC calls. Run exactly **one** instance |
| `surf-imp-paper` | Paper plugin: imp NPC, dialogs, gift editor, `/imp` |

An edited gift is locked in the microservice with a token that the plugin refreshes while the editor is
open; a locked gift cannot be collected. A lock of a crashed server runs out after five minutes.

Every call that moves items carries an operation ID, and the microservice remembers its outcome
(`imp_operations`). Before such a call the plugin writes it, with the items concerned, to
`plugins/surf-imp-paper/journal/` and repeats it until it gets an answer, also after a restart. Items that
come back to a player wait there too until they are online and have room; nothing is dropped on the ground.
The journal belongs to one server: keep the folder, and expect returned items on the server where the gift
was made.

## Running locally

Requirements: JDK 25, MariaDB or PostgreSQL, RabbitMQ. The service tests need Docker and are skipped without it.

1. Create a database `imp`. Pick MariaDB or PostgreSQL with `database-type` in `database.yml`. Gifts are
   limited to 60 KB because of MariaDB's `BLOB` size.
2. Start the microservice once from `run/` so it writes `run/config/database.yml` and
   `run/config/rabbitmq.yml`, fill in the credentials and start it again:
   ```sh
   ./gradlew :surf-imp-microservice:shadowJar
   cd run && java -jar ../surf-imp-microservice/build/libs/surf-imp-microservice-1.0.0-all.jar
   ```
   Tables are created on startup.
3. Start the test server: `./gradlew :surf-imp-paper:runServer`. It needs surf-api-paper-server,
   surf-rabbitmq-paper, surf-core-paper, surf-npc-paper, Nexo, CommandAPI and LuckPerms in
   `surf-imp-paper/run/plugins`. Enter the RabbitMQ credentials in the plugin's `rabbitmq.yml`.

`run/` is git-ignored; credentials never belong in the repository.

## Setup guide

### 1. Requirements

- Paper server with surf-api-paper-server, surf-core-paper, surf-npc-paper, surf-rabbitmq-paper, CommandAPI,
  LuckPerms and [Nexo](https://nexomc.com) (paid plugin). Without Nexo the plugin does not load.
- MariaDB or PostgreSQL and RabbitMQ.

### 2. Build

```sh
./gradlew build :surf-imp-microservice:shadowJar
```

- Plugin: `surf-imp-paper/build/libs/surf-imp-paper-<version>-all.jar`
- Microservice: `surf-imp-microservice/build/libs/surf-imp-microservice-<version>-all.jar`

Always update both together: they talk to each other over an interface that changes between versions.

### 3. Microservice

Run the jar (`java -jar …`, config in `./config`) or build the image from the repository root with
`docker build -f surf-imp-microservice/Dockerfile .` (config in `/app/config`). Fill in `database.yml` and
`rabbitmq.yml` and mount them as secret files. Missing tables and columns are created on startup.

Never run more than one instance: writes are serialized in memory.

The Dockerfile is generated (`./gradlew :surf-imp-microservice:generateMicroserviceDockerfile`), do not edit it
by hand.

### 4. Plugin

1. Put the jar into `plugins/` of every server that should have an imp.
2. Start the server once. It creates `plugins/surf-imp-paper/`.
3. Enter the RabbitMQ credentials in `plugins/surf-imp-paper/rabbitmq.yml` and restart.

### 5. Gift package

1. Create a Nexo item, for example in `plugins/Nexo/items/wichteln.yml`:
   ```yaml
   wichtel_geschenk:
     itemname: "Wichtelgeschenk"
     material: PAPER
     # add a Pack section for your own texture or model, see the Nexo documentation
   ```
   Any existing Nexo item works too, for example `arm_chair` of the Nexo defaults for testing.
2. Put its ID into `plugins/surf-imp-paper/config.yml`:
   ```yaml
   package-item-id: wichtel_geschenk
   ```
3. Run `/imp reload` or restart the server. Packages already handed out keep their look.

The configured item only gives the package its look: name and lore are replaced by the plugin. If the ID does
not exist, gifts cannot be collected (they stay stored) and the console logs an error. Packages that were
handed out earlier keep working after the ID changes.

### 6. Imp NPC

1. Create the NPC with surf-npc (`/npc create`, name, skin and position via `/npc edit`).
2. Link it with `/imp npc <npc>`. The link is a property on the NPC, so it survives restarts as long as surf-npc
   keeps the NPC. Any number of NPCs can be linked.

### 7. Collect date

Set it with `/imp date 2026-12-24T18:00` (Europe/Berlin); it applies to the whole network. A date in the past
opens collecting right away, which is handy for testing.

### 8. End date (optional)

`/imp end 2026-12-30T00:00` (Europe/Berlin): from then on nobody can create or change gifts, but they can still be
collected or taken back. `/imp end none` removes the end. Applies to the whole network.

Update every Paper server before setting an end date: an older plugin does not know the answer "ended" and keeps
the gifts sent there waiting until it is updated.

### 9. Random recipients (optional)

Playtime comes from surf-core. With `exclude-banned`, surf-punish-paper must run on the server with the imp;
without it the menu entry is hidden and the console logs a warning. In `config.yml`, then `/imp reload`:

```yaml
random-recipient:
  enabled: true
  # server-display-name in surf-core's config.yml, case-sensitive
  servers:
    - Survival
  min-playtime-hours: 3
  within-days: 7
  exclude-banned: true
```

The playtime is the total of all listed servers in the last `within-days` days. The sender and everyone they
already gave a gift are never drawn. The list of active players is refreshed every five minutes.

Players with the fewest gifts are drawn first, by chance among equals: nobody is drawn for a second gift while
another eligible player has none. Every gift counts, also those sent by name; withdrawn gifts do not. A drawn
player counts as given while the sender packs the gift, but only on that server, so two servers drawing at the
same moment can pick the same player. While a gift is being sent, a draw at that moment on the same server can
count it more than once, so its recipient may be passed over for that draw.

With `exclude-banned`, every drawn player is checked for a ban right then; if there is one, the next player is
drawn. A player found banned is skipped for five minutes without asking again, so after an unban it can take
that long until they can be drawn. Only the moment of the draw counts: if the player is banned while the sender
still packs the gift, it is sent anyway.

### 10. Check

1. `/imp info` shows the collect date, the end date and the linked NPC.
2. With two accounts: send a gift with a message from the first one.
3. With the second one: collect the package at the NPC, then right-click it. The items and the book arrive and
   nothing is placed in the world.

## Commands

| Command | Permission (`surf.imp.command.imp.*`) |
|---|---|
| `/imp` or `/imp info` – collect date, end date, gift counts, linked NPCs on this server | `.info` |
| `/imp npc <npc>` – makes a surf-npc NPC an imp | `.npc` |
| `/imp npc <npc> remove` – removes the link | `.npc` |
| `/imp date <yyyy-MM-ddTHH:mm\|none>` | `.date` |
| `/imp end <yyyy-MM-ddTHH:mm\|none>` – no new gifts and no changes from then on | `.end` |
| `/imp reload` – reloads `config.yml` on this server | `.reload` |

Every subcommand also requires the base permission `surf.imp.command.imp`. Players need no permission.
