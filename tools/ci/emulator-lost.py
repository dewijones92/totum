#!/usr/bin/env python3
"""Says by name when adb lost CI's emulator during the tests, and keeps what can explain it.

On 25 Dec 2026 the link to an emulator broke 29 s into a shard (run 51732581484). All the job said was "Test failed with
status -1" about a test that had done nothing wrong, and a second later the emulator was gone with everything it knew.

    emulator-lost.py before    just before the tests: which Android and which adb service they start with
    emulator-lost.py after     when Gradle has failed, while the emulator still runs

`after` calls the emulator lost only when it saw that: adb does not reach it now, or Android's kernel or adb's service in
it is another one than before the tests. Then it gives it 30 s to come back, for the record. It runs no test again, its exit
code is always 0, and the job stays red with the exit code Gradle gave. instrumented-shard.sh puts a limit on the whole
script as well. An ordinary failure is left as it is: one line in the log, no message and no wait.

What it keeps goes to build/ci-logs/emulator-lost/, which anyone can read: Android's own logs, adb's log, and the memory,
disk and load of the computer. Never the environment or the command line of a process.
"""
import importlib.util
import json
import os
import pathlib
import re
import subprocess
import sys
import tempfile
from typing import NamedTuple

HERE = pathlib.Path(__file__).resolve().parent


def beside(name: str):
    """A script of this folder as a module: their names have a hyphen, so `import` cannot."""
    spec = importlib.util.spec_from_file_location(name.replace("-", "_"), HERE / f"{name}.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


emulator_ready = beside("emulator-ready")
test_summary = beside("test-summary")

OUT = emulator_ready.OUT / "emulator-lost"
BEFORE = emulator_ready.OUT / "emulator-before-the-tests.json"
RESULTS = ("*/build/outputs/androidTest-results", "*/*/build/outputs/androidTest-results")
LOST = "adb lost the emulator"

# For everything `after` does, for the emulator to come back, and for one question to it.
ALL_S = 55
BACK_S = 30
ASK_S = 5
LOG_S = 15
ADB_LOG_BYTES = 200_000
# The end of a log is the part that counts. After a long run Android gave 43 MB of it (run 51735567553).
LOG_BYTES = 10_000_000
# logcat prints the oldest line first, so a whole log that is cut off loses its end. This many are 7 MB of that log.
LOG_LINES = "60000"

# How Gradle writes down a test it never heard the end of, and a run that stopped before its last test. When our own
# process crashed it says so in place of the count, and that is not this.
CUT_TEST = "Test failed with status -1"
CUT_RUN = re.compile(r"Test run failed to complete\. Expected (\d+) tests?, received (\d+)")

HOST = {
    "memory": ("cat", "/proc/meminfo"),
    "load": ("cat", "/proc/loadavg"),
    "pressure-memory": ("cat", "/proc/pressure/memory"),
    "disk": ("df", "-h"),
    "biggest-processes": ("ps", "-eo", "pid,ppid,stat,etimes,rss,pcpu,comm", "--sort=-rss"),
}


class Machine(emulator_ready.Machine):
    """The emulator and the computer it runs on. The tests of this script use a stand-in."""

    def host(self, *command: str, seconds: float) -> str:
        try:
            done = subprocess.run(command, capture_output=True, text=True, errors="replace", timeout=seconds, check=False)
        except (subprocess.TimeoutExpired, OSError) as problem:
            return f"no answer: {type(problem).__name__}\n"
        return done.stdout

    def save(self, path: pathlib.Path, *arguments: str, seconds: float) -> None:
        """What adb prints goes straight into the file, so an adb that is cut off part way leaves what had arrived."""
        with path.open("wb") as out:
            try:
                subprocess.run(
                    ["adb", "-s", emulator_ready.SERIAL, *arguments],
                    stdout=out, stderr=subprocess.DEVNULL, timeout=seconds, check=False,
                )
            except subprocess.TimeoutExpired:
                print(f"dewidebug emulator-lost: {path.name} was cut off after {seconds:.0f} s")

    def adb_log(self) -> str:
        """The end of the adb server's own log, which says why it called a device offline."""
        path = pathlib.Path(tempfile.gettempdir()) / f"adb.{os.getuid()}.log"
        try:
            return path.read_bytes()[-ADB_LOG_BYTES:].decode("utf-8", errors="replace")
        except OSError as problem:
            return f"no log: {type(problem).__name__}\n"


class Alive(NamedTuple):
    """Which start of Android's kernel, and the process of its system_server and of adb's service. Empty for no answer."""

    boot: str
    system: str
    service: str


UNKNOWN = Alive("", "", "")


class Cut(NamedTuple):
    """A run that ended before its last test. `running` is None when Gradle does not say which one it was in."""

    running: str | None
    finished: int
    expected: int


def cut_run(files) -> Cut | None:
    for path in files:
        failures = test_summary.failures_in(path)
        counts = [found for _, _, message in failures if (found := CUT_RUN.search(message))]
        if counts:
            open_tests = [f"{name.rsplit('.', 1)[-1]}.{test}" for name, test, said in failures if said == CUT_TEST]
            return Cut(open_tests[-1] if open_tests else None, int(counts[0][2]), int(counts[0][1]))
    return None


def results() -> list:
    return test_summary.collect(sorted(folder for pattern in RESULTS for folder in pathlib.Path().glob(pattern)))


def restarted(before: Alive, after: Alive) -> str:
    """Each part by name. Android's apps and services can all restart, with system_server, under a kernel that does not."""
    if another(before.boot, after.boot):
        return "Restarted: all of Android."
    said = {"Restarted": [], "Not restarted": [], "Not known": []}
    for part, old, new in zip(("Android's kernel", "system_server", "adb's service"), before, after):
        said["Not known" if not old or not new else "Restarted" if old != new else "Not restarted"].append(part)
    return " ".join(f"{what}: {', '.join(parts)}." for what, parts in said.items() if parts)


class Look:
    def __init__(self, machine: Machine):
        self.machine = machine
        self.end = machine.now() + ALL_S

    def left(self, most: float) -> float:
        return min(most, self.end - self.machine.now())

    def ask(self, *arguments: str, seconds: float = ASK_S) -> str:
        """What adb printed, or nothing when there was no answer or no time left to ask."""
        limit = self.left(seconds)
        return self.machine.adb(*arguments, seconds=limit) if limit > 0 else ""

    def reached(self) -> bool:
        return self.ask("get-state").strip() == "device"

    def alive(self) -> Alive:
        return Alive(
            boot=self.ask("shell", "cat", "/proc/sys/kernel/random/boot_id").strip(),
            system=self.ask("shell", "pidof", "system_server").strip(),
            service=self.ask("shell", "pidof", "adbd").strip(),
        )

    def back_after(self) -> float | None:
        """How many seconds until adb reached the emulator again, or None when it did not in time."""
        began = self.machine.now()
        while not self.reached():
            if self.machine.now() - began >= BACK_S or self.left(1) <= 0:
                return None
            self.machine.sleep(emulator_ready.POLL_S)
        return self.machine.now() - began

    def keep(self, name: str, text: str) -> None:
        OUT.mkdir(parents=True, exist_ok=True)
        (OUT / name).write_text(text or "no answer\n", encoding="utf-8")

    def keep_log(self, name: str, *arguments: str) -> None:
        OUT.mkdir(parents=True, exist_ok=True)
        path = OUT / name
        if (limit := self.left(LOG_S)) > 0:
            self.machine.save(path, *arguments, seconds=limit)
        arrived = path.read_bytes() if path.exists() else b""
        path.write_bytes(arrived[-LOG_BYTES:] or b"no answer\n")

    def keep_host(self) -> None:
        said = ""
        for name, command in HOST.items():
            said += f"== {name}\n{self.machine.host(*command, seconds=max(1, self.left(ASK_S)))}\n"
        self.keep("host.txt", said)
        self.keep("adb-server.txt", self.machine.adb_log())

    def keep_android(self) -> None:
        self.keep_log("logcat.txt", "logcat", "-b", "all", "-t", LOG_LINES)
        self.keep("kernel.txt", self.ask("shell", "su", "0", "dmesg"))
        self.keep("memory.txt", self.ask("shell", "cat", "/proc/meminfo"))


def before(machine: Machine) -> None:
    alive = Look(machine).alive()
    BEFORE.parent.mkdir(parents=True, exist_ok=True)
    BEFORE.write_text(json.dumps(alive._asdict()), encoding="utf-8")
    print("dewidebug emulator-lost: before the tests, "
          + ", ".join(f"{part} {answer or 'unread'}" for part, answer in alive._asdict().items()))


def was_before() -> Alive:
    try:
        return Alive(**json.loads(BEFORE.read_text(encoding="utf-8")))
    except (OSError, ValueError, TypeError):
        return UNKNOWN


def another(old: str, new: str) -> bool:
    return bool(old and new and old != new)


def after(machine: Machine) -> None:
    look = Look(machine)
    old = was_before()
    reached = look.reached()
    new = look.alive() if reached else UNKNOWN
    cut = cut_run(results())
    lost = not reached or another(old.boot, new.boot) or another(old.service, new.service)
    if not lost and not cut:
        print("dewidebug emulator-lost: adb has the emulator the tests began with, so this failure is not a lost one")
        return
    look.keep_host()
    back = 0.0 if reached else look.back_after()
    if back is not None and not reached:
        new = look.alive()
    # Said before Android's logs are fetched, which takes longest: a script that is stopped has said it by then.
    state = restarted(old, new)
    if lost:
        say_lost(cut, reached, back, state)
    else:
        print(f"dewidebug emulator-lost: the run stopped after {cut.finished} of {cut.expected} tests, and adb has the "
              f"emulator. {state} What can explain it is in {OUT}", flush=True)
    if back is not None:
        look.keep_android()


def say_lost(cut: Cut | None, reached: bool, back: float | None, state: str) -> None:
    where = f" while {cut.running} was running" if cut and cut.running else ", and which test was running is not known"
    count = f" {cut.finished} of {cut.expected} tests had finished." if cut else ""
    if reached:
        again = "It was back when Gradle had ended."
    elif back is None:
        again = "It did not come back in the time it was given."
    else:
        again = f"It came back after {back:.0f} s."
    said = (f"{where}.{count} {again} {state} This does not say whether the change or the machine did it: "
            f"see {OUT} in the reports.")
    print(f"::error title={LOST}::{LOST}{said}", flush=True)
    emulator_ready.summarise(f"🔌 **{LOST}**{said}")


def main(arguments: list[str], machine: Machine) -> int:
    work = {("before",): before, ("after",): after}.get(tuple(arguments))
    if work is None:
        print("usage: emulator-lost.py before|after", file=sys.stderr)
        return 0
    try:
        work(machine)
    except Exception as problem:  # Whatever goes wrong here must not become the reason a job fails, or hide the real one.
        print(f"dewidebug emulator-lost: could not look: {type(problem).__name__}: {problem}")
    return 0


if __name__ == "__main__":
    if os.environ.get("GITHUB_ACTIONS") != "true":
        print("emulator-lost.py runs on GitHub Actions only", file=sys.stderr)
        sys.exit(0)
    sys.exit(main(sys.argv[1:], Machine()))
