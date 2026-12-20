# surf-imp

Secret Santa ("Wichteln") for the network. Players talk to the imp NPC, pack a gift for another player and
choose whether their name is shown. From the collect date on, recipients are told about their gifts and
unwrap them at the imp NPC.

## How it works for players

Clicking the imp NPC opens a menu:

- **New gift** – enter the recipient's name (they must have played on this server before) and whether the
  gift is anonymous. An editor opens: put up to 35 stacks into the framed field, toggle *Anonymous* if you
  like and click *Send* twice. *Cancel* or closing the editor gives the items back.
- **My gifts** – every gift you sent. An open gift can be edited (closing the editor saves it, an emptied
  gift is withdrawn) or withdrawn (items come back). Once collected, a gift can no longer be changed.
- **Collect gifts** – from the collect date on: the gifts waiting for you, one click unwraps one if it fits
  into your inventory.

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
open; a locked gift cannot be collected, so items are neither duplicated nor lost. A lock of a crashed
server runs out after five minutes.

## Running locally

Requirements: JDK 25, MariaDB or PostgreSQL, RabbitMQ.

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
   surf-rabbitmq-paper, surf-core-paper, surf-npc-paper, CommandAPI and LuckPerms in
   `surf-imp-paper/run/plugins`. Enter the RabbitMQ credentials in the plugin's `rabbitmq.yml`.

`run/` is git-ignored; credentials never belong in the repository.

## Deployment

- **Microservice**: `surf-imp-microservice/Dockerfile` (regenerate with
  `./gradlew :surf-imp-microservice:generateMicroserviceDockerfile`, do not edit by hand). Build context is
  the repository root. The service reads its config from `/app/config`, so mount `database.yml` and
  `rabbitmq.yml` there as secret files. Never run more than one replica: writes are serialized in memory.
- **Plugin**: `./gradlew :surf-imp-paper:build`, then put the jar on every server that should have an imp.
- **NPC**: create the NPC with surf-npc (`/npc create`, name, skin and position via `/npc edit`), then link
  it with `/imp npc <npc>`. The link is a property on the NPC, so it survives restarts as long as surf-npc
  keeps the NPC. Any number of NPCs can be linked.
- **Collect date**: `/imp date 2026-12-24T18:00` (Europe/Berlin), valid for the whole network.

## Commands

| Command | Permission (`surf.imp.command.imp.*`) |
|---|---|
| `/imp` or `/imp info` – collect date, gift counts, linked NPCs on this server | `.info` |
| `/imp npc <npc>` – makes a surf-npc NPC an imp | `.npc` |
| `/imp npc <npc> remove` – removes the link | `.npc` |
| `/imp date <yyyy-MM-ddTHH:mm\|none>` | `.date` |

Every subcommand also requires the base permission `surf.imp.command.imp`. Players need no permission.
