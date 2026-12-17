cd D:\ecom\Ecom\ecom-backend
powershell -NoProfile -ExecutionPolicy Bypass -File .\run-all-services.ps1 start
It automatically loads your .env and starts all core backend services in dependency order.
To include the frontend:
.\run-all-services.ps1 start -StartFrontend
To also include legacy alerts and Kafka:
.\run-all-services.ps1 start -StartFrontend -EnableLegacyAlerts
You need Java 21, Maven, MySQL with the required schemas, and your .env configuration. The frontend also requires Node.js/npm. Missing passwords or synchronization keys will prompt you for input.
The E-commerce stack now uses MySQL port 3306. To move the installed Windows
MySQL service from 3307, run PowerShell as Administrator in this directory and
execute:

powershell -NoProfile -ExecutionPolicy Bypass -File .\Set-MySqlPort3306.ps1

Then restart the backend so all services reconnect:

.\run-all-services.ps1 restart

Once started:
- Frontend: http://127.0.0.1:55173
- API gateway: http://localhost:58082
- Eureka: http://localhost:58761
- Logs: D:\ecom\Ecom\.local\logs

For access from another device on the same private network, use the LAN frontend
and gateway URLs printed by the launcher (for example, http://192.168.1.20:55173).
The gateway and frontend listen on the LAN; individual backend services stay
local to this computer. If Windows Firewall blocks access, run PowerShell as
Administrator and allow only these ports from your local subnet:

New-NetFirewallRule -DisplayName 'Ecom development LAN' -Direction Inbound -Action Allow -Protocol TCP -LocalPort 55173,58082 -RemoteAddress LocalSubnet -Profile Private

Make sure the current Wi-Fi/Ethernet network is marked Private in Windows.
Restart or stop backend services:
.\run-all-services.ps1 restart
.\run-all-services.ps1 stop
If you started the frontend, stop it separately:
.\run-all-services.ps1 stop frontend

Test-NetConnection localhost -Port 58082
Invoke-RestMethod http://localhost:58082/actuator/health

macOS and Linux
---------------
Use the Bash launchers from the backend directory. Java 21, Maven,
MySQL, netcat (nc), and curl are required; npm and Node.js are needed only
when starting the frontend. The MySQL server must already be running. The
launcher uses Java 21; it prefers a Java 21 JDK from JAVA_HOME, macOS
java_home, or common local JDK locations. On macOS, select an installed
Java 21 with: export JAVA_HOME=$(/usr/libexec/java_home -v 21)

chmod +x ./run-all-services.sh ./stop-all-services.sh
./run-all-services.sh start
./run-all-services.sh start --frontend
./run-all-services.sh start --legacy-alerts
./run-all-services.sh restart
./run-all-services.sh stop
./run-all-services.sh stop frontend

The launcher loads KEY=value settings from .env beside the script (or env if
.env is absent) without executing the file. Set ENV_FILE to use another path.
Existing environment variables take precedence. Logs and
PID files are stored under ../.local/logs and ../.local/pids. Legacy alerts
require Kafka; the launcher can start it from KAFKA_HOME (or ../tools/kafka
or ./tools/kafka) when its Unix launcher and KRaft config are present.
Unlike the Windows launcher, it does not start a system MySQL service and
will not kill untracked processes to clear a port.

The Windows launcher binds backend services to all network interfaces by
default for same-LAN device access. Allow their TCP ports through Windows
Firewall for LocalSubnet (run PowerShell as Administrator):

    New-NetFirewallRule -DisplayName 'Ecom backend LAN' -Direction Inbound -Action Allow -Protocol TCP -LocalPort 55173,53310,53311,53314,53315,53317,58082,58087,58088,58089,58091,58095,58761,58888 -RemoteAddress LocalSubnet -Profile Any

The frontend uses port 55173. Use the PC's LAN IP with the relevant service
port, such as http://192.168.1.20:58082 for the gateway. Set SERVER_ADDRESS in
.env to change the bind address. The Unix launcher uses SERVER_ADDRESS for its
services as well.


Role	Example username
Super admin	admin
Global admin	globaladmin
Location admin	locationadmin
Store manager	storemanager
Delivery partner	deliverypartner
Customer	demo.customer@example.com
Customer	priya.nair@example.com

The example accounts above are local development seed accounts only. Their
credentials are not production credentials; do not deploy seeded demo users.

sudo chown -R "$(id -un):$(id -gn)" http-sync/target
sh ./run-all-services.sh

Contabo HTTPS domain, CORS, and gateway
---------------------------------------
For the Contabo deployment, the backend repository is at
/root/ECOM/Backend/Ecom-Backed-3 and the private backend environment file is
/root/ECOM/Backend/Ecom-Backed-3/.env. Never commit or publish this file.

Configure the browser origins in the backend .env. On the server:

    cd /root/ECOM/Backend/Ecom-Backed-3
    nano .env

Set or replace FRONTEND_ALLOWED_ORIGINS with the exact HTTPS site origins. Keep
the value comma-separated, with no spaces, URL paths, or trailing slashes:

    FRONTEND_ALLOWED_ORIGINS=https://ahaara.co,https://www.ahaara.co

If temporarily using the public Vite development frontend, also include its
origin, for example http://91.90.82.210:55174. Remove that HTTP origin when
development access is no longer needed. api.ahaara.co is an API destination,
not a frontend origin, so it normally does not belong in this setting. Caddy
must proxy /org-access, /customer-profile, and the other API prefixes to
http://127.0.0.1:58082.

Save .env, then restart the gateway to reload the setting. Unset the variable
first so the launcher reads the saved value from .env:

    unset FRONTEND_ALLOWED_ORIGINS
    ./run-all-services.sh restart Ecom-api-gateway

Verify the production origin from the server:

    curl -i -H 'Origin: https://ahaara.co' http://127.0.0.1:58082/org-access/api/auth/customer/options

Expect HTTP 200 and the response header
Access-Control-Allow-Origin: https://ahaara.co. Check www separately if the
site is also used at https://www.ahaara.co.

If the browser still gets an empty 403, check the request Origin against
FRONTEND_ALLOWED_ORIGINS and inspect the response headers. A 401 with a JSON
message means the request reached authentication and the credentials/account
must be checked; CORS is not the cause.

Database dump restore warning
-----------------------------
Full MySQL dumps can contain DROP TABLE statements and replace data across
multiple databases, including accounts, carts, orders, payments, and
notifications. Back up every target database before restoring, stop backend
services for the restore, and confirm the source data and MySQL version are
appropriate for the server. Do not use mysql --force: a failed restore can
leave a partial import. Start services only after the import exits successfully
and verify each service's startup logs.
