// Logs in and checks the player lands in the ToB lobby.
import { connect, report } from "./lib.mjs";
const client = await connect(process.argv[2], "lobbycheck");
const pos = await client.pos();
report("login lands in the lobby", pos && pos.x >= 10296 && pos.x <= 10336 && pos.z >= 56 && pos.z <= 96, JSON.stringify(pos));
process.exit(0);
