// Joins a test server and carries out orders sent as chat messages starting with "BOT".
// Usage: node bot.js <port> [name]
const mc = require('minecraft-protocol')

const port = Number(process.argv[2])
const username = process.argv[3] || 'Tester'
const MOVING = /entity|position|passenger|vehicle/
const INPUTS = ['forward', 'backward', 'left', 'right', 'jump', 'shift', 'sprint']

function join (attempt) {
  const client = mc.createClient({ host: '127.0.0.1', port, username, auth: 'offline', version: '26.1' })
  let counts = {}
  let bytes = 0
  let sequence = 0
  let playing = false
  let id
  let flight
  const me = { x: 0, y: 0, z: 0, yaw: 0, pitch: 0 }

  client.on('error', error => {
    if (!playing && attempt < 150) setTimeout(() => join(attempt + 1), 1000)
    else console.log('BOT error', error.message)
  })
  client.on('end', reason => { if (playing) { console.log('BOT left', reason); process.exit(0) } })
  client.on('disconnect', packet => console.log('BOT refused', JSON.stringify(packet)))
  client.on('login', packet => {
    playing = true
    id = packet.entityId
    client.write('player_loaded', {})
  })
  client.on('raw', (buffer, meta) => {
    counts[meta.name] = (counts[meta.name] || 0) + 1
    if (MOVING.test(meta.name)) bytes += buffer.length
  })
  // Like a real client: confirm, then say where that put us. The server ignores clicks until it knows.
  client.on('position', packet => {
    clearInterval(flight)
    const flags = packet.flags || {}
    for (const axis of ['x', 'y', 'z', 'yaw', 'pitch']) {
      me[axis] = (flags[axis] ? me[axis] : 0) + packet[axis]
    }
    client.write('teleport_confirm', { teleportId: packet.teleportId })
    client.write('position_look', { ...me, flags: { onGround: false, hasHorizontalCollision: false } })
  })
  client.on('update_health', packet => {
    if (packet.health <= 0) client.write('client_command', { actionId: 'perform_respawn' })
  })
  // Being knocked away is up to the client: fly in a small arc and land at the same height. There are no walls.
  client.on('entity_velocity', packet => {
    if (packet.entityId !== id) return
    const v = { ...packet.velocity }
    const floor = me.y
    clearInterval(flight)
    flight = setInterval(() => {
      me.x += v.x
      me.z += v.z
      me.y = Math.max(floor, me.y + v.y)
      const landed = me.y === floor && v.y <= 0
      v.x *= landed ? 0.546 : 0.91
      v.z *= landed ? 0.546 : 0.91
      v.y = (v.y - 0.08) * 0.98
      client.write('position', { x: me.x, y: me.y, z: me.z, flags: { onGround: landed, hasHorizontalCollision: false } })
      // The server takes one position per client tick, and is told when that is over.
      client.write('tick_end', {})
      if (landed && Math.hypot(v.x, v.z) < 0.01) clearInterval(flight)
    }, 50)
  })
  client.on('chunk_batch_finished', () => client.write('chunk_batch_received', { chunksPerTick: 20 }))
  client.on('systemChat', packet => {
    const order = /BOT ([^"\\]*)/.exec(JSON.stringify(packet))
    if (order) obey(order[1].trim().split(' '))
    else console.log('BOT told', JSON.stringify(packet).slice(0, 400))
  })

  function obey ([what, ...args]) {
    console.log('BOT does', what, args.join(' '))
    if (what === 'click') {
      const [x, y, z] = args.map(Number)
      client.write('block_place', {
        hand: 'main_hand', location: { x, y, z }, direction: 2, cursorX: 0.5, cursorY: 0.5, cursorZ: 0.5,
        insideBlock: false, worldBorderHit: false, sequence: ++sequence
      })
    } else if (what === 'sign') {
      const [x, y, z] = args.slice(0, 3).map(Number)
      const [text1, text2, text3 = ''] = args.slice(3)
      client.write('update_sign', { location: { x, y, z }, isFrontText: true, text1, text2, text3, text4: '' })
    } else if (what === 'input') {
      const inputs = {}
      for (const name of INPUTS) inputs[name] = args.includes(name)
      client.write('player_input', { inputs })
    } else if (what === 'look') {
      client.write('look', { yaw: Number(args[0]), pitch: Number(args[1]), flags: { onGround: false, hasHorizontalCollision: false } })
    } else if (what === 'use') {
      client.write('use_entity', { target: Number(args[0]), hand: 'main_hand', location: { x: 0, y: 1, z: 0 }, sneaking: false })
    } else if (what === 'reset') {
      counts = {}
      bytes = 0
    } else if (what === 'report') {
      const moving = Object.entries(counts).filter(([name]) => MOVING.test(name))
      console.log('BOT report', args.join(' '), JSON.stringify(Object.fromEntries(moving)), 'entity bytes', bytes)
      client.write('chat_command', { command: 'botreport ' + (counts.position || 0) + ' ' + bytes })
    } else if (what === 'quit') {
      client.end('told to')
    }
  }
}

join(0)
