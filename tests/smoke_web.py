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
            for day, count in [("B", 6), ("C", 6), ("D", 6), ("A", 5)]:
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
            # Finisher and ordinary lateral raise share the same working weight.
            click(page, "focus", "finish")
            click(page, "edit-weight", "finish")
            expect(page.locator("#newweight")).to_have_value("7.5")
            click(page, "close")

            click(page, "day", extra='[data-day="A"]')
            click(page, "start-session")
            click(page, "focus", "lateral")
            click(page, "reps", "lateral", '[data-reps="12"]')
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

            # Separate hotel mode: visual guide and timer controls.
            page.goto(url + "/hotel/")
            expect(page.locator("#overview")).to_be_visible()
            page.locator("#start-session").click()
            expect(page.locator("#session-screen")).to_be_visible()
            page.locator("#step-pause").click()
            expect(page.locator("#step-pause")).to_contain_text("Resume")
            page.locator("#step-next").click()
            page.locator("#leave-workout").click()
            expect(page.locator("#overview")).to_be_visible()
            page.locator("#photo-shortcut").click()
            expect(page.locator("#photo-screen")).to_be_visible()
            page.locator("#photo-finish").click()
            expect(page.locator("#photo-complete")).to_be_visible()
            assert not errors, errors
            browser.close()
        print("PASS: 4 workout days, motion, working-weight sharing, session persistence, set editing, history, backup restore, mobile width, hotel timer and photo mode.")
    finally:
        server.shutdown()


if __name__ == "__main__":
    main()
