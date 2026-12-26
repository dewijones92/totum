import http.server
import json
import os
import shutil
import subprocess
import tempfile
import threading
import time
import unittest
import urllib.request
from pathlib import Path

SCRIPTS = Path(__file__).parent
PORT = 18772
NAME = "totum-fetch"
COMPOSE = f"""name: {NAME}

services:
  {NAME}:
    build:
      context: ../totum-cli
      args:
        TOTUM_VERSION: ${{TOTUM_VERSION:?set TOTUM_VERSION}}
    image: {NAME}:${{TOTUM_VERSION}}
    container_name: {NAME}
    environment:
      COMPOSE_FROM: "%s"
    ports:
      - "127.0.0.1:{PORT}:8772"
    stop_grace_period: 1s
    restart: unless-stopped
"""
DOCKERFILE = """FROM python:3.14-alpine
ARG TOTUM_VERSION
ENV TOTUM_VERSION=$TOTUM_VERSION
COPY server.py bad /
CMD ["python", "/server.py"]
"""
SERVER = """import http.server, json, os, time
version = os.environ["TOTUM_VERSION"]
if version in open("/bad").read().split():
    print("never gets up", flush=True)
    time.sleep(3600)
class Answer(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        body = json.dumps({"ok": True, "version": version, "targets": []}).encode()
        self.send_response(200)
        self.end_headers()
        self.wfile.write(body)
    def log_message(self, *args):
        pass
http.server.HTTPServer(("", 8772), Answer).serve_forever()
"""


class Latest(http.server.BaseHTTPRequestHandler):
    tag = ""

    def do_GET(self):
        self.send_response(200)
        self.end_headers()
        self.wfile.write(json.dumps({"tag_name": self.tag, "prerelease": False, "draft": False}).encode())

    def log_message(self, *args):
        pass


@unittest.skipUnless(os.environ.get("TOTUM_REAL_DOCKER") == "1", "needs a docker of its own: set TOTUM_REAL_DOCKER=1")
class GoBackWithRealDockerTest(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp(prefix="go-back-docker-"))
        self.addCleanup(shutil.rmtree, self.dir, True)
        self.assertEqual("", self.docker("ps", "-aq", "--filter", f"name=^{NAME}$"), "never on a machine that has one")
        self.addCleanup(self.docker, "rm", "-f", NAME, check=False)
        self.work = self.dir / "work"
        self.clone = self.dir / "clone"
        self.git("init", "-q", "-b", "main", str(self.work))
        shutil.copytree(SCRIPTS, self.work / "tools" / "pi", ignore=shutil.ignore_patterns("__pycache__"))
        cli = self.work / "server" / "totum-cli"
        cli.mkdir(parents=True)
        (cli / "Dockerfile").write_text(DOCKERFILE)
        (cli / "server.py").write_text(SERVER)
        (cli / "bad").write_text("0.1.2 0.1.6\n")
        self.compose = self.work / "server" / "totum-fetch" / "docker-compose.yml"
        self.compose.parent.mkdir()
        self.compose.write_text(COMPOSE % "release 1")
        self.commit("release 1")
        self.git("clone", "-q", str(self.work), str(self.clone))
        self.latest = http.server.HTTPServer(("127.0.0.1", 0), Latest)
        threading.Thread(target=self.latest.serve_forever, daemon=True).start()
        self.addCleanup(self.latest.server_close)
        self.addCleanup(self.latest.shutdown)
        for name, answer in (("timedatectl", "yes"), ("systemctl", "enabled")):
            fake = self.dir / name
            fake.write_text(f"#!/bin/sh\necho {answer}\n")
            fake.chmod(0o755)

    def docker(self, *args, check=True):
        done = subprocess.run(["docker", *args], capture_output=True, text=True, timeout=60)
        if check:
            self.assertEqual(0, done.returncode, done.stderr)
        return done.stdout.strip()

    def git(self, *args):
        who = ("-c", "user.name=test", "-c", "user.email=test@example.invalid", "-c", "commit.gpgsign=false")
        subprocess.run(["git", *who, *args], check=True, timeout=30)

    def commit(self, message):
        self.git("-C", str(self.work), "add", "-A")
        self.git("-C", str(self.work), "commit", "-q", "-m", message)

    def run_tool(self, tool, *args, **extra):
        env = {
            **{k: v for k, v in os.environ.items() if not k.startswith("TOTUM_")},
            "TOTUM_DEPLOY_DIR": str(self.clone / "server" / "totum-fetch"),
            "TOTUM_HEALTH_URL": f"http://127.0.0.1:{PORT}/health",
            "TOTUM_TARGETS_URL": f"http://127.0.0.1:{PORT}/targets",
            "TOTUM_LATEST_URL": f"http://127.0.0.1:{self.latest.server_port}/latest",
            "TOTUM_TIMEDATECTL": str(self.dir / "timedatectl"),
            "TOTUM_SYSTEMCTL": str(self.dir / "systemctl"),
            "TOTUM_UNSYNCED_STATE": str(self.dir / "unsynced"),
            "TOTUM_WENT_BACK_NOTE": str(self.dir / "went-back.txt"),
            "TOTUM_HEALTHY_MINUTES": "1",
            "TOTUM_HEALTHY_POLL_SECONDS": "2",
            "TOTUM_HEALTH_GRACE_MINUTES": "0",
            **extra,
        }
        done = subprocess.run(
            ["sh", str(self.clone / "tools" / "pi" / tool), *args], env=env, capture_output=True, text=True, timeout=240
        )
        print(f"--- {tool} {' '.join(args)} -> exit {done.returncode}\n{done.stdout}{done.stderr}", flush=True)
        return done

    def update(self, tag, expected):
        Latest.tag = tag
        done = self.run_tool("update-to-latest.sh")
        self.assertEqual(expected, done.returncode)
        return done.stdout

    def running(self):
        with urllib.request.urlopen(f"http://127.0.0.1:{PORT}/health", timeout=5) as answer:
            version = json.load(answer)["version"]
        inside = self.docker("inspect", "-f", "{{.Id}} {{.Image}} {{json .Config.Env}}", NAME).split(" ", 2)
        came_from = next(e for e in json.loads(inside[2]) if e.startswith("COMPOSE_FROM="))
        return version, came_from.removeprefix("COMPOSE_FROM="), inside[0], inside[1]

    def kept(self):
        return set(self.docker("image", "ls", "--format", "{{.Tag}}", NAME).split())

    def test_a_good_release_then_one_that_never_gets_up_then_a_good_newer_one(self):
        self.assertEqual(7, self.run_tool("deploy-when-idle.sh", "0.1.1").returncode, "nothing says the server is down")
        self.assertEqual(0, self.run_tool("deploy-when-idle.sh", "0.1.1", TOTUM_SERVER_DOWN="1").returncode)
        version, compose, first, first_image = self.running()
        self.assertEqual(("0.1.1", "release 1"), (version, compose))

        self.compose.write_text(COMPOSE % "release 2")
        with (self.work / "tools" / "pi" / "deploy-when-idle.sh").open("a") as script:
            script.write("# changed by the pull that the running script makes\n")
        self.commit("release 2, which never gets up")
        said = self.update("v0.1.2", 18)
        self.assertIn("went back: 0.1.2 was not healthy", said)
        version, compose, back, back_image = self.running()
        self.assertEqual(("0.1.1", "release 1"), (version, compose), "the old image with the compose file it had")
        self.assertEqual(first_image, back_image)
        self.assertNotEqual(first, back)
        self.assertIn("release 2", (self.clone / "server/totum-fetch/docker-compose.yml").read_text())

        self.docker("image", "prune", "-f")
        self.assertEqual(first_image, self.docker("image", "inspect", "-f", "{{.Id}}", f"{NAME}:previous"))

        said = self.update("v0.1.2", 18)
        self.assertIn("skipping 0.1.2", said)
        self.assertEqual(back, self.running()[2], "nothing was replaced")

        self.update("v0.1.3", 0)
        self.assertEqual(("0.1.3", "release 2"), self.running()[:2])

        self.docker("stop", NAME)
        self.update("v0.1.4", 0)
        self.assertEqual(("0.1.4", "release 2"), self.running()[:2])
        self.assertEqual({"0.1.4", "0.1.3", "0.1.2", "0.1.1", "previous"}, self.kept(), "four, so none is removed")

        self.docker("rm", "-f", NAME)
        said = self.update("v0.1.5", 0)
        self.assertIn("removed totum-fetch:0.1.2 (1 of 1)", said)
        self.assertEqual("0.1.5", self.running()[0])
        self.assertEqual({"0.1.5", "0.1.4", "0.1.3", "0.1.1", "previous"}, self.kept(), "0.1.1 is remembered")

        said = self.update("v0.1.6", 18)
        self.assertIn("went back: 0.1.6 was not healthy", said)
        self.assertEqual("0.1.5", self.running()[0], "the image to go back to was still there")
        self.assertIn("0.1.1", self.kept(), "an update that failed removes nothing")

        self.update("v0.1.7", 0)
        self.assertEqual("0.1.7", self.running()[0])
        self.assertEqual({"0.1.7", "0.1.6", "0.1.5", "0.1.4", "previous"}, self.kept())

    def test_docker_says_when_a_running_container_answers_nobody_and_when_it_may_be_working(self):
        failing = ("--health-cmd", "false", "--health-interval", "1s", "--health-retries", "1")
        for health, code in ((failing, 0), ((), 7)):
            with self.subTest(health=health):
                self.docker("rm", "-f", NAME, check=False)
                self.docker("run", "-d", "--name", NAME, *health, "python:3.14-alpine", "sleep", "600")
                time.sleep(3)

                done = self.run_tool("deploy-when-idle.sh", "--check", TOTUM_SERVER_DOWN="1")

                self.assertEqual(code, done.returncode)
                self.assertIn("running unhealthy" if health else "running none", done.stdout)


if __name__ == "__main__":
    unittest.main(verbosity=2)
