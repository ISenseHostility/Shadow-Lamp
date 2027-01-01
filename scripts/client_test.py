#!/usr/bin/env python3
"""Plays the mod in the real game, with the mouse and the keyboard, on a server with the finished jar from dist/.

    python3 scripts/client_test.py <fabric|forge|neoforge> <minecraft version> [--players 2]

Gradle starts the game once, to find out how. After that the game is started directly, so that it can join the server
and so that two can run at once. Needs Linux with Xvfb, xdotool and ImageMagick. Screenshots go to the work folder.
"""
import argparse
import asyncio
import fcntl
import json
import os
import pathlib
import re
import shutil
import signal
import subprocess
import sys
import tempfile
import threading
import time

import smoke_test
from smoke_test import LAMP, ROOT, SHADOW

WIDTH, HEIGHT, GUI = 1280, 720, 2
OPTIONS = ('pauseOnLostFocus:false', 'onboardAccessibility:false', 'tutorialStep:none', 'joinedFirstServer:true',
           'skipMultiplayerWarning:true', 'rawMouseInput:false', f'guiScale:{GUI}', 'renderDistance:4', 'simulationDistance:5',
           'maxFps:60', 'soundCategory_master:0.0', 'narrator:0', 'graphicsMode:0', 'fov:0.0', 'chatVisibility:2')
FULL = 'effect give {} minecraft:night_vision 100000 0 true'


class SlowLine:
    """Sits between the game and the server, and passes everything on, later if asked."""

    def __init__(self, target):
        self.target, self.delay, self.port = target, 0.0, smoke_test.free_port()
        ready = threading.Event()
        threading.Thread(target=lambda: asyncio.run(self.serve(ready)), daemon=True).start()
        ready.wait(10)

    async def serve(self, ready):
        server = await asyncio.start_server(self.connect, '127.0.0.1', self.port)
        ready.set()
        async with server:
            await server.serve_forever()

    async def connect(self, reader, writer):
        try:
            far_reader, far_writer = await asyncio.open_connection('127.0.0.1', self.target)
        except OSError:
            writer.close()
            return
        await asyncio.gather(self.pump(reader, far_writer), self.pump(far_reader, writer))

    async def pump(self, reader, writer):
        waiting = asyncio.Queue()

        async def send():
            while (item := await waiting.get()) is not None:
                due, data = item
                await asyncio.sleep(max(0.0, due - time.monotonic()))
                writer.write(data)
                await writer.drain()

        async def receive():
            try:
                while data := await reader.read(65536):
                    waiting.put_nowait((time.monotonic() + self.delay, data))
            finally:
                waiting.put_nowait(None)

        await asyncio.gather(send(), receive(), return_exceptions=True)
        writer.close()


def run_folder(loader, line):
    base = ROOT / 'versions' / line / loader
    return base / ('runs/main/client' if loader == 'forge' and line != '1.20.1' else 'run')


def children(pid):
    found = []
    for task in pathlib.Path(f'/proc/{pid}/task').glob('*/children'):
        for child in task.read_text().split():
            found += [int(child), *children(int(child))]
    return found


def learn_command(loader, minecraft, work):
    """Lets Gradle start the game, copies its command line and environment, and stops it again."""
    line = smoke_test.target_for(loader, minecraft)['line']
    folder = run_folder(loader, line)
    properties = []
    if line == '26.x':
        version = smoke_test.server_version(loader, minecraft)
        version = f'{minecraft}-{version}' if loader == 'forge' else version
        properties = [f'-Pminecraft_26={minecraft}', f'-P{"fabric_api" if loader == "fabric" else loader}_26={version}']
    environment = dict(os.environ, JAVA_HOME=str(smoke_test.java_home(25)), DISPLAY=':none', LIBGL_ALWAYS_SOFTWARE='1')
    # Two builds at once in one folder get in each other's way.
    (ROOT / 'build').mkdir(exist_ok=True)
    with open(ROOT / 'build' / 'gradle.lock', 'w') as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        for attempt in range(5):
            with open(work / 'gradle.log', 'w') as log:
                gradle = subprocess.Popen(['./gradlew', '--no-daemon', '--console=plain', *properties, f':{loader}-{line}:runClient'],
                                          cwd=ROOT, env=environment, stdout=log, stderr=subprocess.STDOUT, start_new_session=True)
            seen = None
            try:
                while gradle.poll() is None:
                    # The game is the only Java that runs in the run folder. Some loaders start it from another Java there.
                    for pid in reversed(children(gradle.pid)):
                        try:
                            if pathlib.Path(os.readlink(f'/proc/{pid}/cwd')) != folder or 'java' not in os.readlink(f'/proc/{pid}/exe'):
                                continue
                            command = pathlib.Path(f'/proc/{pid}/cmdline').read_bytes().decode().split('\0')[:-1]
                            variables = pathlib.Path(f'/proc/{pid}/environ').read_bytes().decode().split('\0')
                        except OSError:
                            continue
                        seen = keep_argument_files(command, work), dict(v.split('=', 1) for v in variables if '=' in v)
                        return seen
                    time.sleep(0.05)
            finally:
                stop_group(gradle)
            print(f'  Gradle did not start the game, trying again: {(work / "gradle.log").read_text()[-300:]!r}', flush=True)
            time.sleep(60)
    raise SystemExit('Gradle never started the game')


def keep_argument_files(command, work):
    """Gradle throws away the files that hold long arguments when the game stops."""
    kept = []
    for i, part in enumerate(command):
        path = pathlib.Path(part[1:]) if part.startswith('@') else None
        if path and path.is_file():
            copy = work / f'arguments-{i}.txt'
            shutil.copy(path, copy)
            part = f'@{copy}'
        kept.append(part)
    return kept


def stop_group(process):
    try:
        os.killpg(process.pid, signal.SIGKILL)
    except ProcessLookupError:
        pass
    process.wait()


class Game:
    """One player: a game in a window of its own, and the hands on its mouse and keyboard."""

    def __init__(self, name, command, environment, folder, work):
        self.name, self.command, self.environment, self.folder, self.work = name, command, environment, folder, work
        self.process = self.screen = None
        self.pictures = 0

    def start(self, port):
        self.folder.mkdir(parents=True, exist_ok=True)
        (self.folder / 'options.txt').write_text('\n'.join(OPTIONS) + '\n')
        (self.folder / 'config').mkdir(exist_ok=True)
        fml = self.folder / 'config' / 'fml.toml'
        settings = re.sub(r'(?m)^earlyWindowControl.*\n?', '', fml.read_text()) if fml.exists() else ''
        fml.write_text('earlyWindowControl = false\n' + settings)

        if self.screen is None:
            read, write = os.pipe()
            self.screen = subprocess.Popen(['Xvfb', '-displayfd', str(write), '-screen', '0', f'{WIDTH}x{HEIGHT}x24', '+extension', 'GLX', '+render', '-noreset'],
                                           pass_fds=(write,), stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, start_new_session=True)
            os.close(write)
            with os.fdopen(read) as number:
                self.display = ':' + number.readline().strip()
            self.runtime = tempfile.mkdtemp(prefix='shadow-lamp-')
        environment = dict(self.environment, DISPLAY=self.display, LIBGL_ALWAYS_SOFTWARE='1', XDG_RUNTIME_DIR=self.runtime)
        # Without this, the newest versions don't open a window on a machine without a graphics card.
        environment['JAVA_TOOL_OPTIONS'] = os.environ.get('JAVA_TOOL_OPTIONS', '') + ' -Drenderpearl.vulkan.allowcpudevice=1'
        command = [self.command[0], *(part for part in self.command[1:] if not part.startswith('-Xmx'))]
        command.insert(1, '-Xmx2G')
        if '--username' in command:
            at = command.index('--username')
            del command[at:at + 2]
        command += ['--username', self.name, '--width', str(WIDTH), '--height', str(HEIGHT), '--quickPlayMultiplayer', f'127.0.0.1:{port}']
        self.log = open(self.work / f'{self.name}.log', 'a')
        self.process = subprocess.Popen(command, cwd=self.folder, env=environment, stdout=self.log, stderr=subprocess.STDOUT, start_new_session=True)

    def alive(self):
        return self.process is not None and self.process.poll() is None

    def stop(self):
        """Pulls the plug, like a crash or a lost connection."""
        if self.process:
            stop_group(self.process)
            self.process = None

    def close(self):
        self.stop()
        if self.screen:
            stop_group(self.screen)
            shutil.rmtree(self.runtime, ignore_errors=True)

    def hands(self, *arguments):
        return subprocess.run(['xdotool', *map(str, arguments)], env=dict(os.environ, DISPLAY=self.display), capture_output=True, text=True).stdout

    def focus(self):
        """There is no window manager, so nobody else gives the window the keyboard."""
        for window in self.hands('search', '--onlyvisible', '--name', '.').split():
            self.hands('windowmove', window, 0, 0)
            self.hands('windowfocus', window)

    def tap(self, key, seconds=0.12):
        self.hands('keydown', key)
        time.sleep(seconds)
        self.hands('keyup', key)

    def click(self, button, seconds=0.12):
        self.hands('mousedown', button)
        time.sleep(seconds)
        self.hands('mouseup', button)

    def point(self, x, y, width=176, height=166):
        """Moves the mouse to a spot in an inventory screen, in the screen's own pixels."""
        left, top = (WIDTH // GUI - width) // 2, (HEIGHT // GUI - height) // 2
        self.hands('mousemove', (left + x) * GUI, (top + y) * GUI)
        time.sleep(0.25)

    def picture(self, what):
        self.pictures += 1
        path = self.work / f'{self.name}-{self.pictures:02}-{what}.png'
        subprocess.run(['import', '-window', 'root', str(path)], env=dict(os.environ, DISPLAY=self.display), capture_output=True)


class Play(smoke_test.Tests):
    def __init__(self, server, minecraft, line):
        super().__init__(server, minecraft)
        self.line = line

    def report(self, what, ok):
        print(f'  {"ok    " if ok else "FAILED"} {what}', flush=True)
        self.passed += ok
        if not ok:
            self.failed.append(what)

    def until(self, test, seconds):
        end = time.time() + seconds
        while time.time() < end:
            if test():
                return True
            time.sleep(0.1)
        return bool(test())

    def number(self, command):
        for line in self.server.run(command):
            if match := re.search(r'(?:entity data|has the following.*): (-?[\d.]+(?:E-?\d+)?)[dfbsL]?\s*$', line):
                return float(match[1])
        return None

    def spot(self, player, axis=0):
        return self.number(f'data get entity {player.name} Pos[{axis}]')

    def has(self, player, item):
        """How many the player carries. Counting them takes nothing away."""
        for line in self.server.run(f'clear {player.name} {item} 0'):
            if match := re.search(r'Found (\d+) matching', line):
                return int(match[1])
        return 0

    def join(self, player):
        seen = len(self.server.lines)
        player.start(self.line.port)
        joined = self.until(lambda: not player.alive() or any(f'{player.name} joined the game' in line for line in self.server.lines[seen:]), 240)
        if not joined or not player.alive():
            player.picture('did-not-join')
            raise TimeoutError(f'{player.name} never joined')
        # The world is on the screen once a key does something.
        def awake():
            player.focus()
            before = self.spot(player, 1)
            player.hands('keydown', 'space')
            moved = self.until(lambda: before is not None and abs((self.spot(player, 1) or before) - before) > 0.2, 1.5)
            player.hands('keyup', 'space')
            return moved
        if not self.until(awake, 120):
            player.picture('does-not-listen')
            raise TimeoutError(f'{player.name} does not listen to the keyboard')
        time.sleep(1)

    def stand(self, player, x, z, yaw, pitch=0, y=100):
        self.server.run(f'tp {player.name} {x} {y} {z} {yaw} {pitch}')
        time.sleep(0.8)

    def act(self, player, action, condition, seconds=8):
        """Does something, and does it again if a slow machine missed it."""
        for _ in range(3):
            action()
            if self.until(lambda: condition(), seconds):
                return True
        return False

    def room(self):
        """A wall at 10 and nothing else: the player brings the lamp. The hole's blocks are easy to tell apart."""
        self.server.run(
            'forceload add 0 0 47 47', 'fill 0 99 0 40 99 24 stone', 'fill 0 100 0 40 110 24 air',
            'fill 10 100 2 10 106 14 stone_bricks', 'setblock 10 100 8 oak_log[axis=x]', 'setblock 10 101 8 sand')

    def shut(self):
        return (self.is_block(10, 100, 8, 'oak_log[axis=x]'), self.is_block(10, 101, 8, 'sand'),
                self.is_block(10, 100, 7, 'stone_bricks'),
                self.is_block(10, 101, 7, 'stone_bricks'), self.is_block(10, 101, 9, 'stone_bricks'))

    def walk(self, player, what, x=7.4, z=8.5, sprint=False, goal=12.0, then=None):
        """Holds the forward key until the player is behind the wall. Being pulled back shows as going nowhere."""
        self.stand(player, x, z, -90)
        time.sleep(self.line.delay * 2)
        seen = len(self.server.lines)
        if sprint:
            player.hands('keydown', 'Control_L')
        player.hands('keydown', 'w')
        start = moved = time.time()
        best, backward, stall, track = x, 0.0, 0.0, []
        while best < goal and time.time() - start < 12:
            now = self.spot(player)
            if now is None:
                continue
            track.append(round(now, 2))
            backward = max(backward, best - now)
            if now > best + 0.01:
                if best > x + 0.3:
                    stall = max(stall, time.time() - moved)
                best, moved = now, time.time()
        player.hands('keyup', 'w')
        if sprint:
            player.hands('keyup', 'Control_L')
        wrong = [line for line in self.server.lines[seen:] if 'moved wrongly' in line or 'moved too quickly' in line]
        ok = best >= goal and backward < 0.05 and stall < 1.5 and not wrong
        self.report(f'{what} (longest stop {stall:.2f} s)', ok)
        if not ok:
            print(f'      {track[-60:]} {wrong}')
        if then:
            then()
        self.expect('  and the wall closes with the same blocks', *self.shut())
        self.stays('  and the player stays behind it', f'positioned 10.8 99 0 if entity @a[name={player.name},dx=20,dy=20,dz=24]', seconds=1 + self.line.delay * 2)

    def craft(self, player):
        s = self.server
        s.run(f'clear {player.name}', *(f'give {player.name} {item}' for item in ('redstone_lamp', 'ender_pearl', 'glass')))
        time.sleep(1)
        player.tap('e')
        time.sleep(1.5)
        for slot, (x, y) in enumerate(((98, 18), (116, 18), (98, 36))):
            player.point(8 + 18 * slot + 8, 142 + 8)
            player.click(1)
            time.sleep(0.4)
            player.point(x + 8, y + 8)
            player.click(1)
            time.sleep(0.4)
        player.picture('crafting')
        player.point(154 + 8, 28 + 8)
        player.click(1)
        time.sleep(0.5)
        player.point(8 + 8, 142 + 8)
        player.click(1)
        time.sleep(0.5)
        player.tap('e')
        made = self.until(lambda: self.has(player, LAMP) == 1 and self.has(player, 'ender_pearl') == 0, 10)
        self.report('three items in the inventory make a lamp', made)
        if not made:
            player.picture('craft-failed')
            s.run(f'clear {player.name}', f'give {player.name} {LAMP}')

    def earned(self, player, name, has='true'):
        return f'if entity @a[name={player.name},advancements={{shadowlamp:{name}={has}}}]'

    def trap(self, player):
        """A floor at 104 with a room under it."""
        s = self.server
        s.run('fill 20 100 4 28 110 12 air', 'fill 20 104 4 28 104 12 stone', f'setblock 24 109 8 {LAMP}[facing=down,lit=true]')
        self.expect('no advancement for a trap yet', self.earned(player, 'trap', 'false'), seconds=2)
        s.run(f'tp {player.name} 24.5 105 8.5 -90 30')
        self.report('you fall through your own shadow', self.until(lambda: (self.spot(player, 1) or 105) < 103, 10))
        self.expect('  and get the advancement', self.earned(player, 'trap'))
        self.expect('  and the floor closes above you', self.is_block(24, 104, 8, 'stone'))
        s.run('fill 20 100 4 28 110 12 air')

    def tooltip(self, player):
        player.tap('e')
        time.sleep(1.5)
        player.point(8 + 8, 142 + 8)
        time.sleep(0.5)
        player.picture('tooltip')
        player.tap('e')
        time.sleep(0.5)
        player.tap('l')
        time.sleep(1.5)
        player.picture('advancements')
        player.tap('l')
        time.sleep(0.5)

    def lit(self, state):
        return self.is_block(4, 100, 8, f'{LAMP}[facing=east,lit={state}]')

    def alone(self, player):
        s = self.server
        self.room()
        s.run(f'gamemode survival {player.name}', FULL.format(player.name))
        self.stand(player, 6.5, 8.5, 90, 39)
        self.craft(player)
        player.tap('1')
        time.sleep(0.5)
        self.stand(player, 6.5, 8.5, 90, 39)
        player.picture('lamp-in-hand')
        self.report('a right-click places the lamp, facing the player', self.act(player, lambda: player.click(3), lambda: s.check(self.lit('false'))))
        self.stand(player, 6.5, 6.5, 45, 21)
        player.picture('lamp-off')
        self.expect('no advancements yet', *(self.earned(player, name, 'false') for name in ('lamp', 'doorway', 'trap', 'key')))
        self.stand(player, 6.5, 8.5, 90, 33)
        player.click(3)
        on = self.until(lambda: s.check(self.lit('true')), 8)
        self.report('a right-click switches it on', on)
        self.expect('  and gives an advancement', self.earned(player, 'lamp'))
        self.stand(player, 6.5, 8.5, 90, 33)
        self.act(player, lambda: player.click(3), lambda: s.check(self.lit('false')))
        player.click(3)
        s.run(f'tp {player.name} 5.5 100 3.5 -45 0')
        time.sleep(0.5)
        player.picture('sparks')
        self.expect('and off and on again', self.lit('true'), *self.shut())
        self.stand(player, 6.5, 6.5, 45, 21)
        player.picture('lamp-on')

        s.run('summon villager 7.5 100 8.5 {NoAI:1b,Silent:1b,Tags:["guest"]}')
        self.expect('a villager in the light opens the wall', self.is_block(10, 100, 8, SHADOW), self.is_block(10, 101, 8, SHADOW))
        self.stand(player, 5.5, 4.5, -60)
        player.picture('hole-front')
        self.stand(player, 16.5, 8.5, 90)
        player.picture('hole-back')
        s.run('tp @e[tag=guest] 0 -200 0')
        self.expect('and it closes when they are gone', *self.shut())

        s.run(f'item replace entity {player.name} hotbar.0 with gold_block')
        self.stand(player, 7.5, 5.5, 0, 28)
        self.act(player, lambda: player.click(3), lambda: s.check(self.is_block(7, 100, 8, 'gold_block')))
        self.expect('a block in the light opens the wall and gives an advancement', self.is_block(10, 100, 8, SHADOW), self.earned(player, 'key'))
        player.picture('advancement')
        s.run(f'clear {player.name} gold_block')
        s.run('setblock 7 100 8 air')
        self.expect('  and the wall closes without it', *self.shut())

        self.stand(player, 7.5, 8.5, -90)
        self.expect('your own shadow is a doorway', self.is_block(10, 100, 8, SHADOW), self.is_block(10, 101, 8, SHADOW))
        player.picture('own-shadow')
        self.expect('  and no advancement for only looking at it', self.earned(player, 'doorway', 'false'), seconds=2)
        self.walk(player, 'you walk through your own shadow')
        self.expect('  and get the advancement', self.earned(player, 'doorway'))
        self.stand(player, 14.5, 8.5, 90)
        player.picture('closed-behind-you')
        self.walk(player, 'you walk through across a seam', z=9.0)
        self.walk(player, 'you sprint through', x=6.0, sprint=True, z=7.6)
        for delay in (0.1, 0.2):
            self.line.delay = delay
            how = f'with {delay * 1000:.0f} ms of delay each way'
            self.walk(player, f'you walk through {how}')
            self.walk(player, f'you sprint through {how}', x=6.0, sprint=True)
            self.line.delay = 0.0
            time.sleep(0.5)

        self.stand(player, 6.5, 8.5, 90, 33)
        player.hands('mousedown', 1)
        broken = self.until(lambda: s.check(self.is_block(4, 100, 8, 'air')), 15)
        player.hands('mouseup', 1)
        self.report('holding the left button breaks the lamp', broken)
        self.stand(player, 4.5, 8.5, 90)
        self.report('and you get it back', self.until(lambda: self.has(player, LAMP) == 1, 10))
        self.tooltip(player)
        self.trap(player)
        self.tree(player)
        self.creative(player)

    def tree(self, player):
        """Older versions only let things grow near a player, so this can't be checked on an empty server."""
        s, rules = self.server, ('randomTickSpeed', 'minecraft:random_tick_speed')
        # The light reaches the player as well, who would fall through a floor of one block.
        s.run('fill 20 98 8 44 99 40 stone', 'fill 24 100 16 40 112 32 air', 'setblock 32 99 24 podzol', 'setblock 32 100 24 oak_sapling[stage=1]', f'setblock 32 112 24 {LAMP}[facing=down,lit=true]')
        time.sleep(0.5)
        s.run('setblock 32 110 24 stone')
        self.stand(player, 26.5, 24.5, -90)
        player.picture('sapling')
        self.expect('the ground under a sapling opens', self.is_block(32, 99, 24, SHADOW))
        s.run(*(f'gamerule {rule} 2000' for rule in rules))
        self.stays('and the sapling waits', self.is_block(32, 100, 24, 'oak_sapling'), self.is_block(32, 99, 24, SHADOW), seconds=5)
        s.run('setblock 32 112 24 air', 'setblock 32 110 24 air')
        self.expect('until the ground is back, and then it grows', self.is_block(32, 100, 24, 'oak_log'), self.is_block(32, 99, 24, 'podzol'), seconds=30)
        s.run(*(f'gamerule {rule} 3' for rule in rules), 'fill 24 100 16 40 112 32 air')
        health, height = self.number(f'data get entity {player.name} Health'), self.spot(player, 1)
        self.report(f'the player is alive and still up here (health {health}, height {height})', bool(health) and height is not None and height > 98)

    def creative(self, player):
        s = self.server
        s.run(f'gamemode creative {player.name}')
        time.sleep(1)
        player.tap('e')
        time.sleep(1.5)
        player.point(27 * 4 + 13, -14, 195, 136)
        player.click(1)
        time.sleep(0.7)
        player.point(80, 60, 195, 136)
        for _ in range(40):
            player.hands('click', 5)
        time.sleep(0.5)
        player.picture('creative-tab')
        player.tap('e')
        time.sleep(0.5)
        s.run(f'gamemode survival {player.name}')

    def together(self, one, two):
        s = self.server
        self.room()
        s.run(f'gamemode survival {two.name}', FULL.format(two.name), f'setblock 4 100 8 {LAMP}[facing=east,lit=true]')
        self.stand(one, 6.6, 8.5, -90)
        self.stand(two, 8.5, 3.5, -90)
        self.expect('the shadow of the other opens the wall', self.is_block(10, 100, 8, SHADOW), self.is_block(10, 101, 8, SHADOW))
        # The lamp is low, so its light passes beside the second player, who only has the shadow of the first.
        self.stand(two, 8.9, 8.5, -90)
        two.picture('through-the-shadow-of-the-other')
        self.stand(one, 6.6, 8.5, -90)
        self.walk(two, 'you walk through the shadow of another player', x=8.9, then=lambda: self.stand(one, 6.6, 20.5, -90))

        self.log_out_inside(one, two)

    def log_out_inside(self, one, two):
        s = self.server
        self.room()
        s.run(f'setblock 4 100 8 {LAMP}[facing=east,lit=true]')
        time.sleep(0.5)
        self.stand_inside(two)
        two.stop()
        self.expect('the hole closes after they log out', f'unless entity @a[name={two.name}]', *self.shut(), seconds=45)
        # In peaceful, wounds heal before anyone sees them. Only one of the two names is right in each version.
        s.run('difficulty normal', 'gamerule naturalRegeneration false', 'gamerule minecraft:natural_health_regeneration false')
        self.come_back(two)

    def restart_inside(self, two, start):
        """Stops the server under a player who stands in a hole. The hole is closed by the time they come back."""
        self.room()
        self.server.run(f'setblock 4 100 8 {LAMP}[facing=east,lit=true]')
        time.sleep(0.5)
        self.stand_inside(two)
        before = self.server
        before.stop()
        two.stop()
        self.server = start()
        self.server.lines[:0] = before.lines
        self.server.wait_for(r'Done \(', 240)
        self.expect('the hole closes after the server restarts', *self.shut(), seconds=45)
        self.come_back(two)

    def stand_inside(self, player):
        self.stand(player, 8.0, 8.5, -90)
        self.expect('a player opens the wall', self.is_block(10, 100, 8, SHADOW))
        self.stand(player, 10.5, 8.5, -90)
        self.stays('and stands in the hole', self.is_block(10, 100, 8, SHADOW), self.is_block(10, 101, 8, SHADOW), seconds=2)

    def come_back(self, two):
        s = self.server
        seen = len(s.lines)
        self.join(two)
        two.picture('back-again')
        # The game pushes you out of a wall if it can, so what counts is where the server had put you.
        spots = [match[1] for line in s.lines[seen:] if (match := re.search(rf'{two.name}\b.* logged in with entity id \d+ at \((.*?)\)', line))]
        x = float(re.split(r'[, ]+', spots[0])[0]) if spots else None
        self.report(f'they come back next to the wall and not in it (x={x})', x is not None and not 9.7 < x < 11.3)
        health = self.number(f'data get entity {two.name} Health')
        self.report(f'and are not hurt (health {health})', health == 20)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('loader', choices=('fabric', 'forge', 'neoforge'))
    parser.add_argument('minecraft')
    parser.add_argument('--players', type=int, choices=(1, 2), default=1)
    parser.add_argument('--work', default=str(ROOT / 'build' / 'client'))
    args = parser.parse_args()
    # Relative names would be looked up in the game's folder.
    base = pathlib.Path(args.work).resolve() / f'{args.loader}-{args.minecraft}'
    shutil.rmtree(base / 'pictures', ignore_errors=True)
    work = base / 'pictures'
    work.mkdir(parents=True)
    command, environment = learn_command(args.loader, args.minecraft, base)
    start, java, port = smoke_test.prepare(args.loader, args.minecraft, smoke_test.server_version(args.loader, args.minecraft),
                                           base / 'server', ROOT / 'dist', ('spawn-protection=0',))
    server = smoke_test.Server(start, base / 'server', java)
    servers = [server]

    def start_again():
        servers.append(smoke_test.Server(start, base / 'server', java))
        return servers[-1]
    line = SlowLine(port)
    play = Play(server, args.minecraft, line)
    players = [Game(name, command, environment, base / name, work) for name in ('One', 'Two')[:args.players]]
    try:
        server.wait_for(r'Done \(', 240)
        server.run('whitelist off', 'difficulty peaceful', 'time set 6000', 'setworldspawn 20 100 20', 'forceload add 0 0 47 47',
                   'fill 0 99 0 40 99 24 stone', 'fill 0 100 0 40 110 24 air')
        for player in players:
            play.join(player)
        play.alone(players[0])
        if args.players == 2:
            play.together(*players)
        play.report('the games are still running', all(player.alive() for player in players))
        if args.players == 2:
            players[0].stop()
            play.restart_inside(players[1], start_again)
    except (TimeoutError, OSError) as error:
        play.report(str(error), False)
        for player in players:
            if player.screen:
                player.picture('at-the-end')
        print('\n'.join(servers[-1].lines[-15:]))
    finally:
        for player in players:
            player.close()
        for server in servers:
            server.stop()
    (base / 'server.log').write_text('\n'.join(servers[-1].lines))
    logs = servers[-1].lines + [text for player in players for text in (work / f'{player.name}.log').read_text(errors='replace').splitlines()]
    trouble = smoke_test.complaints(logs, base)
    play.report('no complaints about the mod in the logs', not trouble)
    for text in trouble[:8]:
        print('      ' + text[:220])
    print(f'{args.loader} {args.minecraft} in the game: {play.passed} passed, {len(play.failed)} failed. Look at the pictures in {work}', flush=True)
    sys.exit(1 if play.failed else 0)


if __name__ == '__main__':
    main()
