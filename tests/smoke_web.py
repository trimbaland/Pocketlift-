"""Run synthetic mobile-browser regression tests (pip install playwright)."""
from functools import partial
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import os
import threading

from playwright.sync_api import sync_playwright, expect

ROOT = Path(__file__).resolve().parents[1]
KEY = "pocketlift-data-v1"


class QuietHandler(SimpleHTTPRequestHandler):
    def log_message(self, *args):
        pass


def click(page, action, key=None, extra=""):
    selector = f'[data-action="{action}"]'
    if key:
        selector += f'[data-key="{key}"]'
    page.locator(selector + extra).first.click()


def log_set(page, key, reps=None):
    """Log the set the dock offers for this exercise, the way a thumb would."""
    button = page.locator(f'#dock [data-action="log"][data-key="{key}"]')
    if not button.count():
        click(page, "focus", key)
    number = page.locator('#dock [data-action="set-other"]')
    while reps is not None and (shown := int(number.inner_text().split()[0])) != reps:
        page.locator(f'#dock [data-action="reps-by"][data-by="{1 if reps > shown else -1}"]').click()
    page.wait_for_timeout(650)  # quick second taps are ignored on purpose
    button.click()


def state(page):
    return page.evaluate("(key) => JSON.parse(localStorage.getItem(key))", KEY)


def main():
    server = ThreadingHTTPServer(("127.0.0.1", 0), partial(QuietHandler, directory=ROOT / "web"))
    threading.Thread(target=server.serve_forever, daemon=True).start()
    url = f"http://127.0.0.1:{server.server_port}"
    errors = []
    try:
        with sync_playwright() as p:
            launch = {"headless": True, "args": ["--no-sandbox"]}
            if os.getenv("CHROMIUM_PATH"):
                launch["executable_path"] = os.environ["CHROMIUM_PATH"]
            browser = p.chromium.launch(**launch)
            context = browser.new_context(viewport={"width": 393, "height": 852}, is_mobile=True, has_touch=True)
            page = context.new_page()
            page.on("pageerror", lambda error: errors.append(str(error)))
            page.on("dialog", lambda dialog: dialog.accept())
            page.goto(url)
            expect(page.locator(".cardex")).to_have_count(5)
            expect(page.locator("h1")).to_have_text("Workout A")
            for day, count in [("B", 6), ("C", 5), ("D", 6), ("A", 5)]:
                click(page, "day", extra=f'[data-day="{day}"]')
                expect(page.locator(".cardex")).to_have_count(count)
            click(page, "focus", "hip")
            click(page, "lightbox", "hip")
            expect(page.locator("#motion-preview")).to_be_visible()
            page.wait_for_function("document.querySelector('#motion-preview').complete && document.querySelector('#motion-preview').naturalWidth > 0")
            click(page, "close")

            click(page, "focus", "lateral")
            click(page, "edit-weight", "lateral")
            page.locator("#newweight").fill("7.5")
            page.locator("#weightform button[type=submit]").click()
            assert state(page)["weights"]["lateral"] == 7.5
            click(page, "day", extra='[data-day="D"]')
            # The same exercise shares one working weight across workouts.
            click(page, "focus", "lateral")
            click(page, "edit-weight", "lateral")
            expect(page.locator("#newweight")).to_have_value("7.5")
            click(page, "close")

            click(page, "day", extra='[data-day="A"]')
            click(page, "start-session")
            click(page, "focus", "lateral")
            # Everything needed to log a set is on screen and uncovered, without scrolling.
            for name in ("log", "reps-by", "add", "subtract"):
                assert page.evaluate("""name => [...document.querySelectorAll(`#dock [data-action="${name}"]`)].every(el => {
                    const r = el.getBoundingClientRect(), hit = document.elementFromPoint(r.x + r.width / 2, r.y + r.height / 2);
                    return r.width >= 44 && r.height >= 44 && el.contains(hit); })""", name), name
            log_set(page, "lateral", 12)
            # An accidental double tap must not log a second set.
            page.locator('#dock [data-action="log"]').click()
            assert sum(len(v) for v in state(page)["draft"]["entries"].values()) == 1
            assert state(page)["draft"]["entries"]["lateral"]["0"]["done"]
            page.reload()
            assert state(page)["draft"]["entries"]["lateral"]["0"]["done"]
            click(page, "focus", "lateral")
            click(page, "set", "lateral", '[data-i="0"]')
            page.locator("#editreps").fill("13")
            page.locator("#setform button[type=submit]").click()
            assert state(page)["draft"]["entries"]["lateral"]["0"]["reps"] == 13
            click(page, "rest-skip")
            click(page, "finish-session")
            expect(page.locator(".review")).to_have_count(1)
            click(page, "close")
            data = state(page)
            assert data["draft"] is None and data["activeWorkout"] == "B"
            assert len(data["history"]) == 1
            click(page, "nav", extra='[data-view="history"]')
            expect(page.locator(".history-item")).to_have_count(1)
            click(page, "nav", extra='[data-view="settings"]')
            click(page, "export")
            backup = page.locator("#backuptext").input_value()
            click(page, "close")
            page.evaluate("(key) => localStorage.removeItem(key)", KEY)
            page.reload()
            click(page, "nav", extra='[data-view="settings"]')
            click(page, "import")
            page.locator("#restoretext").fill(backup)
            click(page, "restore-text")
            assert len(state(page)["history"]) == 1 and state(page)["weights"]["lateral"] == 7.5
            assert page.evaluate("document.documentElement.scrollWidth <= innerWidth"), "Horizontal overflow"

            assert not errors, errors
            browser.close()
        print("PASS: 4 workout days, motion, working-weight sharing, session persistence, set editing, history, backup restore, mobile width.")
    finally:
        server.shutdown()


if __name__ == "__main__":
    main()
