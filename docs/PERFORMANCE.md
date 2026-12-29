# Performance

Measured by the self-test's `bench` mode ([TESTING.md](TESTING.md)) on Paper 26.3 build 278 in a 4-core cloud
container with 1.5 GB of heap. A tick has 50 ms. Your numbers will differ; the proportions should not.

Box-shaped wool airships, flying continuously, nobody watching:

| Craft | Blocks | Drawn | Launch | Worst plugin tick | Plugin, flying straight | Plugin, turning | Whole server, idle | Whole server, straight | Whole server, turning |
|---|---|---|---|---|---|---|---|---|---|
| 3x3x7 | 64 | 59 | 13 ticks | 58.7 ms | 0.221 ms | 0.266 ms | 1.50 ms | 2.12 ms | 2.11 ms |
| 7x5x15 | 526 | 331 | 33 ticks | 3.6 ms | 0.128 ms | 0.306 ms | 1.50 ms | 2.20 ms | 2.33 ms |
| 11x9x31 | 3070 | 1243 | 31 ticks | 4.3 ms | 0.082 ms | 0.585 ms | 1.50 ms | 3.47 ms | 3.83 ms |
| 15x13x41 | 4921 | 1879 | 26 ticks | 6.1 ms | 0.114 ms | 0.895 ms | 1.50 ms | 4.65 ms | 5.64 ms |

- **Drawn** is the number of blocks visible from outside. It decides the cost, not the total.
- **Plugin** columns are this plugin's own time per tick. **Whole server** columns include what the server
  spends on the display entities, about 1.5 to 2 microseconds each per tick. That is the larger part.
- The first launch after a start has one slow tick (59 ms here) while Java loads code. Without the warm-up
  at start-up it was about 330 ms.
- An active craft that stands still costs the plugin almost nothing, but the server still ticks its display
  entities. Only docked crafts are free, which is why unpiloted ones dock themselves.

## Network

Bytes for all entity movement, before compression, sent to one player riding a 35-block car:

| | Per second |
|---|---|
| Driving straight | 0.4 KB |
| Turning | 4 KB |

Driving straight costs one packet per craft and one per rider at each update, whatever the size. Turning
adds one packet of a few bytes per drawn block, and large crafts turn at fewer updates per second.

## Where it could go further

Sending the drawing as packets without entities behind it would remove the server's share almost
completely. It needs server internals that change with every Minecraft version, so it is worth doing only
if large fleets turn out to need it.

## Found by measuring

With every display riding the root directly, the 1,879-block ship cost the server 8 ms per tick. The server
searches the vehicle's whole passenger list once per passenger. Splitting them over carriers of 48 brought
that to 2 to 3 ms and made the cost proportional to size.
