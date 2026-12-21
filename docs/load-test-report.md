# Simulator Load Test Report

**Date:** 21 December 2026 · **Branch:** `simulator-routes`

## 1. Goal
Check that the transport server can handle many drivers sending live
locations at the same time. The course target was 20-30 virtual drivers;
we tested **50** (main test) and **200** (stress test).

## 2. Setup
- **Machine:** MacBook (macOS), server, simulator and admin client on the same machine, `127.0.0.1:9090`.
- **Server:** `TransportServer`, one `ClientHandler` thread per connection, SQLite database, location broadcast every 1 s.
- **Simulator:** `SimulatorPanel` starts N `VirtualDriver` threads. Each driver opens its own socket, sends `REGISTER_DRIVER|SIMxxx`, waits for `REGISTER_OK`, then sends `DRIVER_LOC|id|lat|lon` every 2 s.
- **Routes:** 6 real road routes from Izmir districts to the IEU campus
  (Alsancak 12.3 km, Bornova 20.7 km, Buca 13.7 km, Gaziemir 14.9 km,
  Karşıyaka 22.8 km, Narlıdere 5.8 km). They were downloaded once from OSRM
  (OpenStreetMap data) and stored as CSV files in `src/main/resources/routes/`,
  so the simulator needs no internet connection. Drivers are spread over the
  routes round-robin (`i % 6`) and start at a random point on their route.
  Speed: 200 m per 2 s tick (sped up for the demo).
- **Monitoring:** simulator stats label (connected / messages / errors),
  admin panel Statistics tab ("Drivers online now") and Live Map,
  macOS Activity Monitor.

## 3. Results

| Test | Drivers | Duration | Connected | Messages sent | Errors | Admin "online now" | Java CPU | Threads |
|---|---|---|---|---|---|---|---|---|
| Main | 50 | ~3.5 min | 50 | 5,250 | 0 | 50 | ~4% | 82 |
| Stress | 200 | ~1.7 min | 200 | 10,400 | 0 | 200 | ~20% | 232 |

Expected message rate: 50 drivers × 30 msg/min = 1,500 msg/min. 5,250
messages in about 3.5 minutes matches this, so no messages were lost or delayed
on the simulator side. In both tests every driver was registered, the
admin map showed all drivers moving along the roads and the server
console showed no exceptions.

## 4. Observations
- CPU use grows roughly linearly with the number of drivers (4% → 20% for 4× drivers).
- Thread count grows by about one thread per driver, as expected from the thread-per-connection design.
- The admin map stayed responsive with 200 pins.
- Pressing **Stop** ends all driver threads; `Connected` goes back to 0 (counter decremented in the `finally` block).

## 5. Limitations and future work
- All programs ran on one machine, so network latency is not measured.
- Thread-per-connection works well at this scale; for thousands of clients a thread pool or NIO (non-blocking sockets) would be better.
- Routes are fixed; drivers do not get new routes from random start points (would need a live routing service).
- Server-side latency (time from `DRIVER_LOC` to broadcast) was not measured.