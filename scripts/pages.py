"""Assemble the documentation site from its canonical sources and verify its local links."""

import argparse
import html
import json
import posixpath
import re
import shutil
import sys
import xml.etree.ElementTree as ET
from html.parser import HTMLParser
from pathlib import Path
from string import Template
from urllib.parse import unquote, urlsplit, urlunsplit

from audit import ARTIFACT, ROOT, AuditError, archive_scan, require, version
from build import verified_test_counts

SOURCE = ROOT / "src/site"
SITE = ROOT / "target/pages"
GUIDE = "user-guide/index.html"
GUIDE_ALIAS = "guide/index.html"
ROUTES = {
    "README.md": "index.html",
    "docs/user-guide.md": GUIDE,
    "docs/consumer-examples.md": "examples/index.html",
    "docs/release.md": "release/index.html",
    "docs/adr/0001-required-package-boundaries.md": "decisions/required-package-boundaries.html",
    "docs/adr/0002-enterprise-architecture-policies.md": "decisions/enterprise-architecture-policies.html",
    "docs/local-package-presence-guard.md": "decisions/local-package-presence-guard.html",
    "CHANGELOG.md": "CHANGELOG.html",
    "SECURITY.md": "SECURITY.html",
    "LICENSE": "LICENSE",
}
COVERAGE = ROOT / "target/site/jacoco"
NAVIGATION = (
    ("User Guide", "user-guide/"), ("Examples", "examples/"),
    ("Javadoc", "javadoc/"), ("Coverage", "coverage/"),
)


def markdown_to_html(source, *, guide=False):
    import markdown

    parser = markdown.Markdown(extensions=("fenced_code", "tables", "toc", "sane_lists"),
                               extension_configs={"toc": {"toc_depth": "2-2"}})
    output = (parser.convert(source).replace("<pre>", '<pre tabindex="0">')
              .replace("<table>", '<div class="table-scroll" tabindex="0"><table>')
              .replace("</table>", "</table></div>"))
    if guide:
        intro, heading, sections = output.partition("<h2 ")
        require(heading, "The User Guide needs sections for its index.")
        output = (f'<header class="guide-intro">{intro}</header><div class="guide-layout">'
                  f'<nav class="guide-index" aria-label="On this page"><p>On this page</p>{parser.toc}</nav>'
                  f'<div class="guide-sections">{heading}{sections}</div></div>')
    return output


def rewrite_links(body, source, route):
    def rewrite(match):
        address = urlsplit(html.unescape(match[1]))
        if not address.path or address.scheme or address.netloc:
            return match[0]
        canonical = posixpath.normpath(posixpath.join(posixpath.dirname(source), unquote(address.path)))
        require(canonical in ROUTES, f"Documentation has an unmapped relative link in {source}.")
        location = posixpath.relpath(ROUTES[canonical], start=posixpath.dirname(route) or ".")
        if location.endswith("/index.html"):
            location = location.removesuffix("index.html")
        if canonical == "README.md" and address.fragment not in {"quick-start", "installation", "policies", "reference", "local-verification"}:
            require(not address.fragment, f"README section is not present on Pages in {source}.")
        return 'href="' + html.escape(urlunsplit(("", "", location, address.query, address.fragment))) + '"'

    return re.sub(r'href="([^"]*)"', rewrite, body)


def percent(covered, missed):
    require(covered > 0 and missed >= 0, "Invalid or empty JaCoCo coverage data.")
    return f"{100 * covered / (covered + missed):.2f}%"


def coverage_badges():
    report = ET.parse(COVERAGE / "jacoco.xml").getroot()
    result = {}
    for kind, filename, label in (("LINE", "coverage", "line coverage"), ("BRANCH", "branches", "branch coverage")):
        record = report.find(f"counter[@type='{kind}']")
        require(record is not None, f"JaCoCo {kind.lower()} coverage is missing.")
        result[kind] = percent(int(record.get("covered", "0")), int(record.get("missed", "-1")))
        badge = {"schemaVersion": 1, "label": label, "message": result[kind], "color": "teal"}
        (SITE / "badges" / f"{filename}.json").write_text(json.dumps(badge, indent=2) + "\n", encoding="utf-8")
    return result


def copy_coverage():
    # Keep JaCoCo's native report and add mobile containment only to the Pages copy.
    report = SITE / "coverage"
    shutil.copytree(COVERAGE, report, ignore=shutil.ignore_patterns("jacoco.xml", "jacoco.csv"))
    with (report / "jacoco-resources/report.css").open("ab") as stylesheet:
        stylesheet.write(b"\n" + (SOURCE / "coverage.css").read_bytes())
    for path in report.rglob("*.html"):
        body = path.read_text(encoding="utf-8")
        body = body.replace("<head>", '<head><meta name="viewport" content="width=device-width, initial-scale=1">', 1)
        body = re.sub(r'(<table class="coverage"[^>]*>.*?</table>)',
                      r'<div class="coverage-scroll" role="region" aria-label="Coverage table" tabindex="0">\1</div>',
                      body, flags=re.S)
        path.write_text(body, encoding="utf-8")


def page(route, title, body, layout, *, section=None):
    relative = posixpath.relpath(".", posixpath.dirname(route) or ".")
    prefix = "" if relative == "." else relative + "/"
    template = Template((SOURCE / "page.html").read_text(encoding="utf-8"))
    current = GUIDE if route == GUIDE_ALIAS else route
    links = []
    for label, destination in NAVIGATION:
        active = ' aria-current="page"' if current == destination + "index.html" else ""
        links.append(f'<a href="{prefix}{destination}"{active}>{label}</a>')
    breadcrumb = (f'<nav class="breadcrumbs" aria-label="Breadcrumb"><a href="{prefix}index.html">Overview</a>'
                  f'<span aria-current="page">{html.escape(section)}</span></nav>') if section else ""
    canonical = f'<link rel="canonical" href="{prefix}user-guide/">' if current == GUIDE else ""
    target = SITE / route
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(template.substitute(title=html.escape(title), root=prefix, content=body, layout=layout,
                                         navigation="\n".join(links), breadcrumb=breadcrumb, canonical=canonical),
                      encoding="utf-8")


def assemble():
    require(not SITE.is_symlink() and (COVERAGE / "index.html").is_file(),
            "Run Maven verification before Pages assembly.")
    if SITE.exists():
        shutil.rmtree(SITE)
    SITE.mkdir(parents=True)
    (SITE / "badges").mkdir()
    (SITE / ".nojekyll").touch()
    shutil.copyfile(ROOT / "LICENSE", SITE / "LICENSE")
    shutil.copytree(SOURCE / "assets", SITE / "assets")
    copy_coverage()

    current = version()
    javadoc = ROOT / "target" / f"{ARTIFACT}-{current}-javadoc.jar"
    for name, data in archive_scan("javadoc", javadoc.read_bytes(), current).items():
        if not name.startswith("META-INF/"):
            path = SITE / "javadoc" / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
    badge = coverage_badges()
    tests = verified_test_counts()

    readme = (ROOT / "README.md").read_text(encoding="utf-8")
    snippets = {}
    for language in ("xml", "java"):
        blocks = re.findall(rf"^\x60{{3}}{language}\s*\n.*?^\x60{{3}}\s*$", readme, re.M | re.S)
        require(len(blocks) == 1, f"README must contain one canonical {language} example.")
        snippets[language] = markdown_to_html(blocks[0])
    build = re.search(r"^\x60{3}sh\s*\n.*?^\x60{3}\s*$", readme, re.M | re.S)
    require(build, "README lacks the local verification example.")
    hero = Template((SOURCE / "index.html").read_text(encoding="utf-8")).substitute(
        version=html.escape(current), install=snippets["xml"], quickstart=snippets["java"],
        build=markdown_to_html(build[0]),
        line=badge["LINE"], branch=badge["BRANCH"], producer_tests=tests["Producer"],
        consumer_tests=tests["Packaged consumer"]
    )
    page("index.html", "Enterprise Architecture Rules", hero, "landing")

    for source, route in ROUTES.items():
        if source in {"README.md", "LICENSE"}:
            continue
        markdown = (ROOT / source).read_text(encoding="utf-8")
        title = re.search(r"^# (.+)$", markdown, re.M)
        require(title, f"Missing page title in {source}.")
        guide = route == GUIDE
        body = rewrite_links(markdown_to_html(markdown, guide=guide), source, route)
        label = "User Guide" if guide else title[1]
        document = f"<article>{body}</article>"
        name = f"{label} · Enterprise Architecture Rules"
        page(route, name, document, "shell doc guide" if guide else "shell doc", section=label)
        if guide:
            page(GUIDE_ALIAS, name, document, "shell doc guide", section=label)


class Document(HTMLParser):
    VOID = {"area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param",
            "source", "track", "wbr"}

    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.identifiers = set()
        self.references = []
        self.tags = set()
        self.duplicate_ids = False
        self.language = None
        self.doctype = False
        self.open_tags = []
        self.mismatched_tags = False

    def handle_decl(self, declaration):
        self.doctype |= declaration.casefold() == "doctype html"

    def handle_endtag(self, tag):
        if tag in self.VOID:
            return
        if self.open_tags and self.open_tags[-1] == tag:
            self.open_tags.pop()
        else:
            self.mismatched_tags = True

    def handle_starttag(self, tag, attrs):
        self.tags.add(tag)
        if tag not in self.VOID:
            self.open_tags.append(tag)
        attributes = dict(attrs)
        if tag == "html":
            self.language = attributes.get("lang")
        identifier = attributes.get("id")
        if identifier:
            self.duplicate_ids |= identifier in self.identifiers
            self.identifiers.add(identifier)
        if tag == "a" and attributes.get("name"):
            self.identifiers.add(attributes["name"])
        for attr in ("href", "src"):
            if attributes.get(attr):
                self.references.append(attributes[attr])


def validate():
    authored = set(ROUTES.values()) | {GUIDE_ALIAS}
    required = authored | {
        ".nojekyll", "javadoc/index.html", "coverage/index.html", "badges/coverage.json",
        "badges/branches.json", "assets/site.css", "assets/theme.js",
    }
    # Compare against the actual published paths even on case-insensitive filesystems.
    files = {path.relative_to(SITE).as_posix(): path for path in SITE.rglob("*") if path.is_file()}
    for route in sorted(required):
        require(route in files, f"Required Pages route missing: {route}")
    documents = {}
    for route in sorted(name for name in files if name.endswith(".html")):
        doc = Document()
        doc.feed(files[route].read_text(encoding="utf-8"))
        doc.close()
        if route in authored:
            require(doc.doctype and doc.language == "en" and {"title", "main", "h1", "nav"} <= doc.tags
                    and not doc.duplicate_ids and not doc.open_tags and not doc.mismatched_tags,
                    f"Invalid semantic HTML, unbalanced tags, or duplicate IDs in {route}.")
        documents[route] = doc

    checked = 0
    for route, document in documents.items():
        for link in document.references:
            address = urlsplit(link)
            if address.scheme in {"http", "https", "mailto"}:
                continue
            require(not address.scheme and not address.netloc and not address.path.startswith("/"),
                    f"Non-relative or unsupported local link in {route}.")
            path = posixpath.normpath(posixpath.join(posixpath.dirname(route), unquote(address.path))) if address.path else route
            require(path != ".." and not path.startswith("../"), f"Local link leaves Pages in {route}.")
            if address.path.endswith("/") or path not in files:
                path = posixpath.join(path, "index.html").removeprefix("./")
            require(path in files, f"Broken local link in {route}.")
            if address.fragment and path in documents:
                require(unquote(address.fragment) in documents[path].identifiers, f"Broken section link in {route}.")
            checked += 1
    print(f"Verified {len(documents)} HTML pages and {checked} local link references.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check-only", action="store_true")
    args = parser.parse_args()
    try:
        if not args.check_only:
            assemble()
        validate()
    except AuditError as failure:
        sys.exit(str(failure))
    except (OSError, ET.ParseError, UnicodeError):
        sys.exit("Could not read the Pages sources or verified build output.")
