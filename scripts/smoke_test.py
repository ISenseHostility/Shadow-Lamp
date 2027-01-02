#!/usr/bin/env python3
"""Plays through the mod's rules on a real server, with the finished jar from dist/ in its mods folder.

    python3 scripts/smoke_test.py <fabric|forge|neoforge> <minecraft version> [--loader-version x] [--work folder]

With --upgrade-from <folder>, it makes a world with an older release first (the folder holds its jars, named as in
dist/), opens it with the jar from dist/, and checks that nothing in it changed.

Installs the server into the work folder (kept for next time), then types vanilla commands into its console. Needs the
right Java for that Minecraft version, in JAVA_HOME_17_X64 / _21_ / _25_ (as on GitHub's runners) or JAVA_HOME.
"""
import argparse
import json
import os
import pathlib
import queue
import re
import shutil
import socket
import subprocess
import sys
import threading
import time
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent
FABRIC_LOADER, FABRIC_INSTALLER = '0.20.1', '2.0.1'
LAMP, SHADOW = 'shadowlamp:shadow_lamp', 'shadowlamp:shadow'
# Ours to worry about if one of these shows up next to the mod's name.
TROUBLE = re.compile(r'ERROR|WARN|Exception|Couldn.t|Failed|Unknown', re.I)


def download(url, path):
    if path.exists():
        return path
    for attempt in range(5):
        try:
            # Forge's site turns away Python's default user agent.
            request = urllib.request.Request(url, headers={'User-Agent': 'shadow-lamp-smoke-test'})
            with urllib.request.urlopen(request, timeout=60) as response:
                part = path.with_suffix('.part')
                part.write_bytes(response.read())
                part.rename(path)
                return path
        except OSError as error:
            print(f'  download failed ({error}), trying again', flush=True)
            time.sleep(4 * (attempt + 1))
    raise SystemExit(f'could not download {url}')


def java_home(version):
    for home in (os.environ.get(f'JAVA_HOME_{version}_X64'), f'/usr/lib/jvm/java-{version}-openjdk-amd64', os.environ.get('JAVA_HOME')):
        if home and pathlib.Path(home, 'bin', 'java').exists():
            return pathlib.Path(home)
    raise SystemExit(f'Java {version} not found')


def install(loader, minecraft, version, work, java):
    """Returns the command that starts the server."""
    if loader == 'fabric':
        base = 'https://meta.fabricmc.net/v2/versions/loader'
        download(f'{base}/{minecraft}/{FABRIC_LOADER}/{FABRIC_INSTALLER}/server/jar', work / 'server-launch.jar')
        return [java / 'bin' / 'java', '-Xmx1500M', '-jar', 'server-launch.jar', 'nogui']
    if not (work / 'run.sh').exists():
        if loader == 'forge':
            url = f'https://maven.minecraftforge.net/net/minecraftforge/forge/{minecraft}-{version}/forge-{minecraft}-{version}-installer.jar'
        elif minecraft == '1.20.1':
            url = f'https://maven.neoforged.net/releases/net/neoforged/forge/{version}/forge-{version}-installer.jar'
        else:
            url = f'https://maven.neoforged.net/releases/net/neoforged/neoforge/{version}/neoforge-{version}-installer.jar'
        installer = download(url, work / 'installer.jar')
        for attempt in range(4):
            result = subprocess.run([java / 'bin' / 'java', '-jar', installer.name, '--installServer'], cwd=work, capture_output=True, text=True)
            if result.returncode == 0 and (work / 'run.sh').exists():
                break
            print(f'  install failed, trying again: {result.stdout[-200:]!r}', flush=True)
            time.sleep(5)
        else:
            raise SystemExit('could not install the server')
    (work / 'user_jvm_args.txt').write_text('-Xmx1500M\n')
    return ['bash', 'run.sh', 'nogui']


class Server:
    def __init__(self, command, work, java):
        env = dict(os.environ, JAVA_HOME=str(java), PATH=f'{java}/bin:{os.environ["PATH"]}')
        self.process = subprocess.Popen([str(c) for c in command], cwd=work, env=env, text=True, errors='replace', bufsize=1,
                                        stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, start_new_session=True)
        self.lines, self.fresh, self.count = [], queue.Queue(), 0
        threading.Thread(target=self.read, daemon=True).start()

    def read(self):
        for line in self.process.stdout:
            self.lines.append(line.rstrip())
            self.fresh.put(line)
        self.fresh.put(None)

    def wait_for(self, pattern, seconds):
        """Everything up to the first line that matches."""
        seen, end = [], time.time() + seconds
        while True:
            try:
                line = self.fresh.get(timeout=max(0.01, end - time.time()))
            except queue.Empty:
                raise TimeoutError(f'no {pattern!r} after {seconds} s') from None
            if line is None:
                raise TimeoutError(f'the server stopped while waiting for {pattern!r}')
            seen.append(line)
            if re.search(pattern, line):
                return seen

    def run(self, *commands):
        """Runs commands and returns what the server printed."""
        self.count += 1
        token = f'sync-{self.count}-'
        self.process.stdin.write('\n'.join(commands) + f'\nsay {token}\n')
        self.process.stdin.flush()
        return self.wait_for(token, 30)

    def check(self, condition):
        return any('yes-it-is' in line for line in self.run(f'execute {condition} run say yes-it-is'))

    def stop(self):
        if self.process.poll() is None:
            try:
                self.process.stdin.write('stop\n')
                self.process.stdin.flush()
                self.process.wait(60)
            except (OSError, subprocess.TimeoutExpired):
                self.process.kill()


class Tests:
    def __init__(self, server, minecraft):
        self.server, self.minecraft, self.failed, self.passed = server, minecraft, [], 0

    def expect(self, what, *conditions, seconds=15):
        """Passes as soon as all conditions hold."""
        end = time.time() + seconds
        while not (ok := all(self.server.check(c) for c in conditions)) and time.time() < end:
            time.sleep(0.1)
        self.report(what, ok)

    def stays(self, what, *conditions, seconds=1.5):
        """Passes only if the conditions keep holding for a while."""
        end = time.time() + seconds
        ok = True
        while ok and time.time() < end:
            ok = all(self.server.check(c) for c in conditions)
        self.report(what, ok)

    def report(self, what, ok):
        print(f'  {"ok  " if ok else "FAIL"} {what}', flush=True)
        self.passed += ok
        if not ok:
            self.failed.append(what)

    @staticmethod
    def is_block(x, y, z, block):
        return f'if block {x} {y} {z} {block}'

    def build_room(self):
        """A lamp at 4 looking east, and a wall of mixed blocks at 10."""
        self.server.run(
            'forceload add 0 0 47 47',
            'fill 0 99 0 40 110 24 air',
            'fill 0 99 0 40 99 24 stone',
            'fill 10 100 4 10 106 12 stone',
            'setblock 10 100 8 oak_log[axis=x]',
            'setblock 10 101 8 sand',
            'setblock 11 100 8 wall_torch[facing=east]',
            f'setblock 4 100 8 {LAMP}[facing=east,lit=true]',
        )

    def hero(self, x, tag, extra='NoAI:1b,NoGravity:1b,'):
        self.server.run(f'summon zombie {x} 100 8.5 {{{extra}Silent:1b,Invulnerable:1b,PersistenceRequired:1b,Tags:["{tag}"]}}')

    # What is put on the floor or the wall, and the block it needs there.
    ON_FLOOR = (
        (('redstone_wire', 'stone'), ('rail[shape=north_south]', 'stone'), ('poppy', 'grass_block'), ('oak_sapling', 'dirt'), ('oak_door[half=lower]', 'stone'),
         ('lever[face=floor]', 'stone'), ('torch', 'stone'), ('stone_button[face=floor]', 'stone'), ('nether_sprouts', 'crimson_nylium')),
        (('redstone_torch', 'stone'), ('powered_rail[shape=north_south]', 'stone'), ('brown_mushroom', 'podzol'), ('stone_pressure_plate', 'stone'),
         ('dead_bush', 'sand'), ('sunflower[half=lower]', 'grass_block'), ('dandelion', 'dirt'), ('activator_rail[shape=north_south]', 'stone'), ('oak_sign', 'stone')))
    # These cover their block well enough to keep the light off it, so it doesn't open.
    COVERS = ('repeater', 'comparator', 'snow[layers=1]', 'white_carpet')
    ON_WALL = (('wall_torch[facing=east]', 'stone'), ('redstone_wall_torch[facing=east]', 'stone'), ('lever[face=wall,facing=east]', 'stone'),
               ('stone_button[face=wall,facing=east]', 'stone'), ('ladder[facing=east]', 'stone'), ('vine[west=true]', 'stone'),
               ('tripwire_hook[facing=east]', 'stone'), ('oak_wall_sign[facing=east]', 'stone'), ('cocoa[facing=west]', 'jungle_log[axis=y]'))

    def attached(self, where, things, spots, behind, plate):
        """Opens the wall behind nine things, then changes a block next to each of them."""
        s = self.server
        for (thing, block), (x, y, z) in zip(things, spots):
            dx, dy = behind
            s.run(f'setblock {x + dx} {y + dy} {z} {block}', f'setblock {x} {y} {z} {thing}')
            if 'half=lower' in thing:
                s.run(f'setblock {x} {y + 1} {z} {thing.replace("lower", "upper")}')
        s.run(f'setblock {plate[0]} {LAMP}[facing={"down" if where == "floor" else "east"},lit=true]')
        time.sleep(0.5)
        s.run(f'fill {plate[1]} stone')
        dx, dy = behind
        holes = [self.is_block(x + dx, y + dy, z, SHADOW) for x, y, z in spots]
        self.expect(f'the {where} opens behind nine things', *holes)
        for _, (x, y, z) in zip(things, spots):
            s.run(f'setblock {x} {y} {z + 1} glass', f'setblock {x} {y} {z + 1} air')
        still = {thing: self.is_block(x, y, z, thing.split('[')[0]) for (thing, _), (x, y, z) in zip(things, spots)}
        time.sleep(0.3)
        gone = [thing for thing, condition in still.items() if not s.check(condition)]
        self.report(f'they stay on the {where} if something next to them changes{": lost " + ", ".join(gone) if gone else ""}', not gone and all(map(s.check, holes)))
        s.run(f'fill {plate[1]} air')
        self.expect('  and the blocks behind them come back', *(self.is_block(x + dx, y + dy, z, block) for (_, block), (x, y, z) in zip(things, spots)))
        x, y, z = spots[0]
        s.run(f'setblock {x + dx} {y + dy} {z} air')
        self.expect('  and one still breaks off without its block', self.is_block(x, y, z, 'air'))
        s.run('kill @e[type=item]')

    def things_stay(self):
        s = self.server
        s.run('kill @e[tag=cow]')
        for things in self.ON_FLOOR:
            s.run('fill 18 100 2 30 110 14 air', 'fill 18 103 2 30 104 14 stone')
            self.attached('floor', things, [(x, 105, z) for x in (22, 24, 26) for z in (6, 8, 10)], (0, -1), ('24 109 8', '23 107 7 25 107 9'))
        s.run('fill 18 105 2 30 110 14 air', *(f'setblock {22 + i} 105 8 {thing}' for i, thing in enumerate(self.COVERS)), f'setblock 24 109 8 {LAMP}[facing=down,lit=true]')
        time.sleep(0.5)
        s.run('fill 23 107 7 25 107 9 stone')
        self.expect('the floor opens around repeaters and carpets', self.is_block(23, 104, 10, SHADOW))
        s.run(*(f'setblock {22 + i} 105 {z} {block}' for i in range(4) for z in (7, 9) for block in ('glass', 'air')))
        self.stays('and they stay as well', *(self.is_block(22 + i, 105, 8, thing.split('[')[0]) for i, thing in enumerate(self.COVERS)))
        s.run('fill 18 100 2 30 110 14 air', 'fill 24 100 2 24 110 14 stone')
        self.attached('wall', self.ON_WALL, [(25, y, z) for y in (102, 104, 106) for z in (6, 8, 10)], (-1, 0), ('19 104 8', '21 103 7 21 105 9'))
        s.run('fill 18 100 2 30 110 14 air')

    def comparators(self):
        """One right next to the lamp, and one that reads it through a block."""
        s, spots = self.server, ('4 100 9', '4 100 6')
        reads = lambda signal, word='if': [f'{word} data block {spot} {{OutputSignal:{signal}}}' for spot in spots]
        self.build_room()
        s.run('setblock 4 100 7 stone', *(f'setblock {spot} comparator[facing={facing}]' for spot, facing in zip(spots, ('north', 'south'))))
        self.stays('a comparator reads nothing without a shadow', *reads(0))
        s.run('setblock 9 100 8 gold_block')
        self.expect('one block in shadow makes a signal of 1', *reads(1))
        s.run('setblock 9 100 8 air')
        self.expect('  and it stops with the shadow', *reads(0))
        s.run('setblock 5 100 8 gold_block')
        self.expect('a big shadow makes a signal of 15', *reads(15))
        s.run(f'setblock 4 100 8 {LAMP}[facing=east,lit=false]', 'setblock 5 100 8 air', f'setblock 4 100 8 {LAMP}[facing=east,lit=true]')
        self.expect('  and it stops as well', *reads(0))
        s.run('setblock 9 100 8 gold_block')
        self.expect('the lamp gives a signal again', *reads(1))
        s.run('setblock 4 100 8 air')
        self.expect('  until it is gone', *reads(0))
        s.run('setblock 9 100 8 air', 'setblock 4 100 7 air', *(f'setblock {spot} air' for spot in spots))

    def quiet_blocks(self):
        """Blocks that do something when they are placed or a moment later: a hole must not make them, or stop them."""
        s = self.server
        self.build_room()
        self.hero(7.5, 'opener')
        s.run('tp @e[tag=opener] 7.5 100 20.5')
        # In this order, so that the pumpkin doesn't find any snow yet.
        wall = {102: 'carved_pumpkin', 101: 'snow_block', 100: 'snow_block'}
        s.run(*(f'setblock 10 {y} 8 {block}' for y, block in wall.items()))
        time.sleep(0.5)
        s.run('fill 6 100 8 6 102 8 stone')
        self.expect('a pumpkin on snow opens', *(self.is_block(10, y, 8, SHADOW) for y in wall))
        s.run('fill 6 100 8 6 102 8 air')
        self.expect('  and comes back', *(self.is_block(10, y, 8, block) for y, block in wall.items()))
        self.stays('  and does not turn into a golem', *(self.is_block(10, y, 8, block) for y, block in wall.items()), 'unless entity @e[type=snow_golem]')

        s.run('setblock 10 102 8 stone', 'setblock 10 101 8 stone', 'setblock 11 100 8 air', 'setblock 10 100 8 redstone_lamp[lit=true]')
        time.sleep(0.5)
        # The change next to it makes the lamp notice that it has no power. It waits four ticks before it goes out.
        s.run('setblock 11 100 8 glass', 'tp @e[tag=opener] 7.5 100 8.5')
        self.expect('a redstone lamp that is about to go out opens', self.is_block(10, 100, 8, SHADOW))
        s.run('tp @e[tag=opener] 7.5 100 20.5')
        self.expect('  and goes out when it is back', self.is_block(10, 100, 8, 'redstone_lamp[lit=false]'))
        s.run('kill @e[tag=opener]', 'setblock 11 100 8 air')

    def redstone_in_the_wall(self):
        """A hole still passes on the redstone that goes through its block, and the block catches up with what it missed."""
        s, lamp = self.server, self.is_block(10, 99, 8, 'redstone_lamp[lit=true]')
        self.build_room()
        self.hero(7.5, 'opener')
        away, back = 'tp @e[tag=opener] 7.5 100 20.5', 'tp @e[tag=opener] 7.5 100 8.5'
        for what, block, behind in (('a lever on a hole', 'stone', 'lever[face=wall,facing=east,powered=true]'), ('a hidden block of redstone', 'redstone_block', 'air')):
            s.run(away)
            self.expect('the wall is closed', f'unless block 10 100 8 {SHADOW}')
            s.run('setblock 11 100 8 air', 'setblock 10 99 8 stone', f'setblock 10 100 8 {block}', f'setblock 11 100 8 {behind}', 'setblock 10 99 8 redstone_lamp[lit=true]')
            self.stays(f'{what}: the lamp below is on', lamp, seconds=0.7)
            s.run(back)
            self.expect('  the wall opens', self.is_block(10, 100, 8, SHADOW))
            # Makes the lamp look again whether it has power.
            s.run('setblock 11 99 8 glass', 'setblock 11 99 8 stone')
            self.stays('  the lamp stays on', lamp, self.is_block(10, 100, 8, SHADOW))
            s.run(away)
            self.expect('  and is still on when the wall is back', self.is_block(10, 100, 8, block), lamp)
        s.run('setblock 11 100 8 air', 'setblock 10 99 8 stone', 'setblock 10 100 8 redstone_lamp')
        for state, block in (('true', 'redstone_block'), ('false', 'air')):
            s.run(back)
            self.expect('a hidden redstone lamp opens', self.is_block(10, 100, 8, SHADOW))
            s.run(f'setblock 11 100 8 {block}', away)
            self.expect(f'  and comes back {"on" if state == "true" else "off"}, like its redstone', self.is_block(10, 100, 8, f'redstone_lamp[lit={state}]'))
        s.run('setblock 11 100 8 air', 'setblock 10 100 8 piston[facing=east]', back)
        self.expect('a hidden piston opens', self.is_block(10, 100, 8, SHADOW))
        s.run('setblock 10 99 8 redstone_block', away)
        self.expect('  and pushes when it is back', self.is_block(10, 100, 8, 'piston[facing=east,extended=true]'), self.is_block(11, 100, 8, 'piston_head[facing=east]'))
        s.run('setblock 10 99 8 stone')
        self.expect('  and pulls back without redstone', self.is_block(10, 100, 8, 'piston[facing=east,extended=false]'), self.is_block(11, 100, 8, 'air'))
        s.run('kill @e[tag=opener]')

    def azaleas(self):
        """An azalea turns the ground under it into dirt when it grows, which would be the end of the hidden block."""
        s, count = self.server, 'Count:64b' if self.minecraft == '1.20.1' else 'count:64'
        s.run('fill 18 100 2 30 122 14 air', 'fill 18 104 2 30 104 14 podzol', 'setblock 24 105 8 azalea',
              f'setblock 23 105 8 dispenser[facing=east]{{Items:[{{Slot:0b,id:"minecraft:bone_meal",{count}}}]}}', f'setblock 24 119 8 {LAMP}[facing=down,lit=true]')
        time.sleep(0.5)
        s.run('setblock 24 115 8 stone')
        self.expect('the ground under an azalea opens', self.is_block(24, 104, 8, SHADOW))

        def feed():
            for _ in range(16):
                s.run('setblock 22 105 8 redstone_block')
                time.sleep(0.25)
                s.run('setblock 22 105 8 air')
                time.sleep(0.1)
        feed()
        self.stays('  and bone meal does not make a tree of it', self.is_block(24, 104, 8, SHADOW), self.is_block(24, 105, 8, 'azalea'))
        s.run('setblock 24 115 8 air', 'setblock 24 119 8 air')
        self.expect('  until the ground is back', self.is_block(24, 104, 8, 'podzol'))
        feed()
        self.expect('  and then it does', self.is_block(24, 105, 8, 'oak_log'))
        s.run('fill 18 100 2 30 122 14 air', 'kill @e[type=item]')

    def fire_and_leaves(self):
        """A fire asks the block under it whether it may go on, and leaves ask the one next to them whether it is a log."""
        s = self.server
        fire, leaves = self.is_block(22, 105, 6, 'fire'), self.is_block(26, 105, 10, 'oak_leaves[distance=1]')
        # The newest versions only let a fire burn near a player. The others don't know this rule.
        s.run('gamerule minecraft:fire_spread_radius_around_player -1', 'kill @e[tag=cow]', 'fill 18 100 2 30 110 14 air', 'fill 18 104 2 30 104 14 stone',
              'setblock 22 104 6 netherrack', 'setblock 22 105 6 fire[age=15]', 'setblock 19 105 3 fire[age=15]',
              'setblock 26 104 10 oak_log', 'setblock 26 105 10 oak_leaves[distance=1,persistent=false]', f'setblock 24 109 8 {LAMP}[facing=down,lit=true]')
        time.sleep(0.5)
        s.run('fill 23 107 7 25 107 9 stone')
        self.expect('the ground under a fire and leaves opens', self.is_block(22, 104, 6, SHADOW), self.is_block(26, 104, 10, SHADOW))
        # Makes the leaves look again how far away their log is.
        s.run('setblock 26 105 11 glass', 'setblock 26 105 11 air')
        self.stays('  the fire burns on, and the leaves still know their log', fire, leaves, seconds=6)
        self.expect('  while a fire on stone goes out', self.is_block(19, 105, 3, 'air'))
        s.run('fill 23 107 7 25 107 9 air')
        self.expect('  and the ground comes back', self.is_block(22, 104, 6, 'netherrack'), self.is_block(26, 104, 10, 'oak_log'), fire, leaves)
        s.run('setblock 22 104 6 stone', 'setblock 26 104 10 stone', 'setblock 22 105 6 fire[age=15]')
        self.expect('  without it, the fire goes out and the leaves let go', self.is_block(22, 105, 6, 'air'), 'unless block 26 105 10 oak_leaves[distance=1]')
        s.run('fill 18 100 2 30 110 14 air')

    def comparators_at_the_wall(self):
        """One comparator right behind a block that gives a signal, and one that reads such a block through another."""
        s, spots = self.server, ('11 100 8', '12 101 8')
        high, signal = ('respawn_anchor[charges=2]', 7) if self.minecraft == '1.20.1' else ('copper_bulb[lit=true]', 15)
        reads = [f'if data block {spot} {{OutputSignal:{value}}}' for spot, value in zip(spots, (7, signal))]
        self.build_room()
        self.hero(5.6, 'opener')
        s.run('tp @e[tag=opener] 5.6 100 20.5', 'setblock 11 100 8 air', 'setblock 11 101 8 stone', 'setblock 12 100 8 stone',
              *(f'setblock {spot} comparator[facing=west]' for spot in spots), 'setblock 10 100 8 respawn_anchor[charges=2]', f'setblock 10 101 8 {high}')
        self.expect('comparators read two blocks in the wall', *reads)
        s.run('tp @e[tag=opener] 5.6 100 8.5')
        self.expect('  the wall opens', self.is_block(10, 100, 8, SHADOW), self.is_block(10, 101, 8, SHADOW))
        # Makes them read again.
        s.run('setblock 11 100 9 glass', 'setblock 11 100 9 air', 'setblock 12 101 9 glass', 'setblock 12 101 9 air')
        self.stays('  and they still read the hidden blocks', *reads, self.is_block(10, 100, 8, SHADOW), self.is_block(10, 101, 8, SHADOW))
        s.run('tp @e[tag=opener] 5.6 100 20.5')
        self.expect('  which come back', self.is_block(10, 100, 8, 'respawn_anchor[charges=2]'), self.is_block(10, 101, 8, high), *reads)
        s.run('setblock 10 100 8 stone', 'setblock 10 101 8 stone')
        self.expect('  and they stop when those are gone', *(f'if data block {spot} {{OutputSignal:0}}' for spot in spots))
        s.run('kill @e[tag=opener]', 'fill 11 100 8 12 101 8 air')

    def first_run(self):
        s = self.server
        open_low, open_high = self.is_block(10, 100, 8, SHADOW), self.is_block(10, 101, 8, SHADOW)
        shut_low, shut_high = self.is_block(10, 100, 8, 'oak_log[axis=x]'), self.is_block(10, 101, 8, 'sand')
        no_sand = 'unless entity @e[type=falling_block]'
        self.build_room()
        self.stays('a lit wall stays a wall', shut_low, shut_high)
        self.hero(7.5, 'hero')
        self.expect('a shadow opens the wall', open_low)
        self.stays('the hole stays open while the shadow is on it', open_low, 'if entity @e[tag=hero]')
        self.stays('a torch on the far side stays on the wall', self.is_block(11, 100, 8, 'wall_torch[facing=east]'))
        self.stays('the rest of the wall is untouched', self.is_block(10, 100, 5, 'stone'), self.is_block(10, 105, 8, 'stone'))
        s.run('tp @e[tag=hero] 5.6 100 8.5')
        self.expect('closer to the lamp, the shadow is bigger', open_low, open_high)
        s.run('tp @e[tag=hero] 7.5 100 20.5')
        self.expect('the same blocks come back', shut_low, shut_high)
        self.stays('sand doesn\'t fall after its hole closes', shut_high, no_sand)

        s.run('fill 10 100 4 10 106 12 obsidian')
        s.run(f'setblock 4 100 8 {LAMP}[facing=east,lit=false]', f'setblock 4 100 8 {LAMP}[facing=east,lit=true]', 'tp @e[tag=hero] 7.5 100 8.5')
        self.stays('obsidian never opens', self.is_block(10, 100, 8, 'obsidian'))

        s.run('tp @e[tag=hero] 7.5 100 20.5', 'fill 10 100 4 10 106 12 stone', f'setblock 4 100 8 {LAMP}[facing=east,lit=false]', 'tp @e[tag=hero] 7.5 100 8.5')
        self.stays('an unlit lamp does nothing', self.is_block(10, 100, 8, 'stone'))
        s.run('tp @e[tag=hero] 7.5 100 20.5', 'setblock 4 100 7 redstone_block')
        self.expect('redstone switches it on', self.is_block(4, 100, 8, f'{LAMP}[lit=true,powered=true]'))
        s.run('tp @e[tag=hero] 7.5 100 8.5')
        self.expect('and it works', open_low)
        s.run('setblock 4 100 7 air')
        self.expect('redstone switches it off and the hole closes', self.is_block(4, 100, 8, f'{LAMP}[lit=false,powered=false]'), self.is_block(10, 100, 8, 'stone'))

        s.run('tp @e[tag=hero] 7.5 100 20.5', f'setblock 4 100 8 {LAMP}[facing=east,lit=true]')
        time.sleep(0.5)
        s.run('tp @e[tag=hero] 7.5 100 8.5')
        self.expect('the hole is open again', open_low)
        self.hero(10.5, 'guest')
        s.run('setblock 4 100 8 air')
        self.stays('a hole never closes on someone inside', open_low, seconds=2)
        s.run('tp @e[tag=guest] 14.5 100 20.5')
        self.expect('without a lamp it closes once they leave', self.is_block(10, 100, 8, 'stone'))

        # Straight down: a floor at 104 with a room below it, and a cow that can't walk but can fall.
        s.run('fill 20 104 4 28 104 12 stone', f'setblock 24 109 8 {LAMP}[facing=down,lit=true]')
        time.sleep(0.5)
        s.run('summon cow 24.5 105 8.5 {Silent:1b,Tags:["cow"]}', 'effect give @e[tag=cow] slowness 1000 200 true')
        self.expect('a mob falls through the floor', 'positioned 20 100 4 if entity @e[tag=cow,dx=8,dy=2,dz=8]')
        self.expect('and the floor closes above it', self.is_block(24, 104, 8, 'stone'), 'positioned 20 100 4 if entity @e[tag=cow,dx=8,dy=2,dz=8]')

        s.run(f'setblock 30 100 20 {LAMP}', 'setblock 30 100 20 air destroy')
        self.expect('breaking the lamp drops it', f'if entity @e[type=item,nbt={{Item:{{id:"{LAMP}"}}}}]')
        if self.minecraft != '1.20.1':
            grid = ','.join(f'{{Slot:{i}b,id:"minecraft:{item}",count:1}}' for i, item in enumerate(('redstone_lamp', 'ender_pearl', 'glass')))
            s.run('kill @e[type=item]', f'setblock 34 101 20 crafter[orientation=down_south]{{Items:[{grid}]}}', 'setblock 35 101 20 redstone_block')
            self.expect('a crafter can make it', f'if entity @e[type=item,nbt={{Item:{{id:"{LAMP}"}}}}]')

        s.run('tp @e[tag=hero] 7.5 100 20.5', 'kill @e[tag=guest]')
        self.comparators()
        self.quiet_blocks()
        self.redstone_in_the_wall()
        self.comparators_at_the_wall()
        self.fire_and_leaves()
        self.azaleas()
        self.things_stay()

        # Leave a hole open for the restart.
        self.build_room()
        s.run('tp @e[tag=hero] 5.6 100 8.5', 'kill @e[tag=guest]', 'kill @e[tag=cow]')
        self.expect('a hole is open before the restart', open_low, open_high)
        # And one that a block holds open, with a redstone lamp behind it that gets power in the meantime.
        s.run('fill 10 100 20 10 106 24 stone', 'setblock 10 100 22 redstone_lamp', f'setblock 4 100 22 {LAMP}[facing=east,lit=true]')
        time.sleep(0.5)
        s.run('setblock 8 100 22 gold_block')
        self.expect('a redstone lamp is hidden before the restart', self.is_block(10, 100, 22, SHADOW))
        s.run('setblock 11 100 22 redstone_block')
        s.run('save-all flush')

    def second_run(self):
        s = self.server
        self.expect('the hole is still open after a restart', self.is_block(10, 100, 8, SHADOW), 'if entity @e[tag=hero]')
        s.run('tp @e[tag=hero] 7.5 100 20.5')
        self.expect('the blocks survived the restart', self.is_block(10, 100, 8, 'oak_log[axis=x]'), self.is_block(10, 101, 8, 'sand'))
        s.run('tp @e[tag=hero] 7.5 100 8.5')
        self.expect('the lamp still remembers its wall', self.is_block(10, 100, 8, SHADOW))
        self.expect('the redstone lamp is still hidden', self.is_block(10, 100, 22, SHADOW))
        s.run('setblock 8 100 22 air')
        self.expect('and comes back on, for the power it got before the restart', self.is_block(10, 100, 22, 'redstone_lamp[lit=true]'))


class UpgradeTests(Tests):
    """The first run is on the old jar, the second on the new one."""
    THINGS = {'the lit lamp': (4, 100, 8), 'the unlit lamp': (4, 100, 20), 'the lamp with a key': (4, 100, 32),
              'the open hole': (10, 100, 32), 'the lamps in a chest': (2, 100, 2)}
    before = None

    def saved(self):
        """Everything the game has stored about each block, as text."""
        found = {}
        for what, (x, y, z) in self.THINGS.items():
            lines = [line for line in self.server.run(f'data get block {x} {y} {z}') if 'block data:' in line]
            found[what] = lines[0].split('block data:', 1)[1].strip() if lines else None
        return found

    def first_run(self):
        s = self.server
        self.build_room()
        s.run(
            'fill 0 99 14 40 99 40 stone', 'fill 0 100 14 40 110 40 air',
            'fill 10 100 16 10 106 24 stone', f'setblock 4 100 20 {LAMP}[facing=east,lit=false]',
            'fill 10 100 28 10 106 36 stone', 'setblock 10 100 32 oak_log[axis=x]', f'setblock 4 100 32 {LAMP}[facing=east,lit=true]',
            'setblock 4 100 33 comparator[facing=north]', 'setblock 2 100 2 chest', f'item replace block 2 100 2 container.4 with {LAMP} 5')
        time.sleep(0.5)
        s.run('setblock 8 100 32 gold_block')
        self.expect('a block in the light holds a hole open in the old version', self.is_block(10, 100, 32, SHADOW))
        self.hero(7.5, 'hero')
        self.expect('the lit lamp works in the old version', self.is_block(10, 100, 8, SHADOW))
        s.run('tp @e[tag=hero] 7.5 100 14.5')
        self.expect('and its wall closes', self.is_block(10, 100, 8, 'oak_log[axis=x]'))
        s.run('save-all flush')
        self.before = self.saved()
        self.report('the old version saved everything', all(self.before.values()))

    def second_run(self):
        s = self.server
        lit, unlit, key = (self.is_block(4, 100, z, f'{LAMP}[facing=east,lit={lit},powered=false]') for z, lit in ((8, 'true'), (20, 'false'), (32, 'true')))
        self.stays('the lamps and the hole are as they were', lit, unlit, key, self.is_block(10, 100, 32, SHADOW), self.is_block(8, 100, 32, 'gold_block'))
        for what, data in self.saved().items():
            self.report(f'{what} kept its data', data is not None and data == self.before[what])
        self.expect('a comparator that was already there starts to read the lamp', 'unless data block 4 100 33 {OutputSignal:0}')
        s.run('setblock 8 100 32 air')
        self.expect('the hole gives back its block', self.is_block(10, 100, 32, 'oak_log[axis=x]'))
        s.run('tp @e[tag=hero] 7.5 100 8.5')
        self.expect('the lit lamp still works', self.is_block(10, 100, 8, SHADOW))
        s.run('tp @e[tag=hero] 7.5 100 14.5')
        self.expect('and gives back its blocks', self.is_block(10, 100, 8, 'oak_log[axis=x]'), self.is_block(10, 101, 8, 'sand'))
        s.run('setblock 4 100 19 redstone_block')
        time.sleep(0.5)
        s.run('tp @e[tag=hero] 7.5 100 20.5')
        self.expect('the unlit lamp can be switched on', self.is_block(10, 100, 20, SHADOW))


def complaints(log, work):
    """Lines where something went wrong with the mod. Paths don't count: the project's own folder is named after it."""
    lines = (line.replace(str(work.resolve()), '').replace(str(ROOT), '') for line in log)
    return [line for line in lines if 'shadow' in line.lower() and TROUBLE.search(line)]


def free_port():
    with socket.socket() as s:
        s.bind(('127.0.0.1', 0))
        return s.getsockname()[1]


def prepare(loader, minecraft, version, work, folder, properties=()):
    """Sets up a server with an empty world. Returns the command that starts it, its Java, and its port."""
    name = {'fabric': 'Fabric', 'forge': 'Forge', 'neoforge': 'NeoForge'}[loader]
    target = target_for(loader, minecraft)
    (work / 'mods').mkdir(parents=True, exist_ok=True)
    java, port = java_home(target['java']), free_port()
    jar = finished_jar(target, folder)
    print(f'{name} {minecraft} ({version}) with {jar.name}', flush=True)
    command = install(loader, minecraft, version, work, java)

    shutil.rmtree(work / 'world', ignore_errors=True)
    use_jar(jar, work)
    if loader == 'fabric':
        for old in (work / 'mods').glob('fabric-api-*.jar'):
            if old.name != f'fabric-api-{version}.jar':
                old.unlink()
        download(f'https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/{version}/fabric-api-{version}.jar', work / 'mods' / f'fabric-api-{version}.jar')
    # Running this script means agreeing to https://aka.ms/MinecraftEULA for the test server.
    (work / 'eula.txt').write_text('eula=true\n')
    (work / 'server.properties').write_text('\n'.join((
        'level-type=minecraft\\:flat', 'generate-structures=false', 'spawn-monsters=false',
        'online-mode=false', 'server-ip=127.0.0.1', f'server-port={port}', 'view-distance=4', 'simulation-distance=4',
        'pause-when-empty-seconds=-1', 'max-tick-time=-1', 'difficulty=normal', *properties, '')))
    return command, java, port


def target_for(loader, minecraft):
    name = {'fabric': 'Fabric', 'forge': 'Forge', 'neoforge': 'NeoForge'}[loader]
    return next(t for t in json.loads((ROOT / 'targets.json').read_text()) if minecraft in t['minecraft'] and name in t['loaders'])


def server_version(loader, minecraft):
    return json.loads((ROOT / 'scripts' / 'servers.json').read_text())[loader][minecraft]


def finished_jar(target, folder):
    jars = sorted(folder.glob(f'shadow-lamp-{target["loader"]}-{target["line"]}-*.jar'))
    if len(jars) != 1:
        raise SystemExit(f'expected one jar for {target["loader"]} {target["line"]} in {folder}, found {len(jars)}')
    return jars[0]


def use_jar(jar, work):
    for old in (work / 'mods').glob('shadow-lamp*.jar'):
        old.unlink()
    shutil.copy(jar, work / 'mods')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('loader', choices=('fabric', 'forge', 'neoforge'))
    parser.add_argument('minecraft')
    parser.add_argument('--loader-version', help='default: the one in servers.json')
    parser.add_argument('--work', default=str(ROOT / 'build' / 'smoke'))
    parser.add_argument('--upgrade-from', help='folder with the jars of an older release, to start the world with')
    args = parser.parse_args()
    version = args.loader_version or server_version(args.loader, args.minecraft)
    work = pathlib.Path(args.work) / f'{args.loader}-{args.minecraft}{"-" + version if args.loader_version else ""}{"-upgrade" if args.upgrade_from else ""}'
    dist = ROOT / 'dist'
    command, java, _ = prepare(args.loader, args.minecraft, version, work, pathlib.Path(args.upgrade_from) if args.upgrade_from else dist)

    log, tests = [], None
    for part in ('first_run', 'second_run'):
        if args.upgrade_from and part == 'second_run':
            use_jar(finished_jar(target_for(args.loader, args.minecraft), dist), work)
        server = Server(command, work, java)
        tests = tests or (UpgradeTests if args.upgrade_from else Tests)(server, args.minecraft)
        tests.server = server
        try:
            server.wait_for(r'Done \(', 240)
            getattr(tests, part)()
        except (TimeoutError, OSError) as error:
            tests.report(f'{part}: {error}', False)
            print('\n'.join(server.lines[-25:]))
        finally:
            server.stop()
        log += server.lines
    (work / 'smoke.log').write_text('\n'.join(log))
    trouble = complaints(log, work)
    tests.report('no complaints about the mod in the log', not trouble)
    for line in trouble[:8]:
        print('      ' + line[:220])
    name = {'fabric': 'Fabric', 'forge': 'Forge', 'neoforge': 'NeoForge'}[args.loader]
    print(f'{name} {args.minecraft}: {tests.passed} passed, {len(tests.failed)} failed', flush=True)
    sys.exit(1 if tests.failed else 0)


if __name__ == '__main__':
    main()
