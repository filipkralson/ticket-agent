"""Draws the C2 (container) diagrams of the C4 model into SVG. Run: python3 docs/diagrams/c2.py

Positions are set by hand, because automatic layouts led the lines around the whole picture.
"""

import base64
from html import escape
from pathlib import Path

HERE = Path(__file__).parent
ICONS = HERE.parent / "img" / "icons"
BLUE, NAVY, GREY, INK = "#1168BD", "#08427B", "#7A828C", "#1B2733"
FONT = "font-family='Segoe UI,Helvetica,Arial,sans-serif'"


def text(x, y, value, size=16, color=INK, weight=400, anchor="start"):
    return (
        f"<text x='{x}' y='{y}' font-size='{size}' fill='{color}' font-weight='{weight}' "
        f"text-anchor='{anchor}'>{escape(value)}</text>"
    )


def box(x, y, w, h, name, technology, lines, icons, kind="container"):
    fill, stroke = ("#F3F4F6", GREY) if kind == "external" else ("#EAF3FC", BLUE)
    look = f"fill='{fill}' stroke='{stroke}' stroke-width='2'"
    if kind == "database":
        out = [
            f"<path d='M{x} {y + 12}v{h - 24}a{w / 2} 12 0 0 0 {w} 0v-{h - 24}' {look}/>",
            f"<ellipse cx='{x + w / 2}' cy='{y + 12}' rx='{w / 2}' ry='12' {look}/>",
        ]
    else:
        out = [f"<rect x='{x}' y='{y}' width='{w}' height='{h}' rx='10' {look}/>"]
    middle = y + h / 2 + (8 if kind == "database" else 0)
    size = 34 if len(icons) > 1 else 46
    top = middle - (len(icons) * (size + 4) - 4) / 2
    for number, icon in enumerate(icons):
        data = base64.b64encode((ICONS / f"{icon}.svg").read_bytes()).decode()
        out.append(
            f"<image x='{x + 14 + (46 - size) / 2}' y='{top + number * (size + 4)}' width='{size}' height='{size}' "
            f"href='data:image/svg+xml;base64,{data}'/>"
        )
    left, line = x + 74, middle - (44 + 21 * len(lines)) / 2 + 17
    out.append(text(left, line, name, 20, weight=700))
    out.append(text(left, line + 21, f"[{technology}]", 14, "#56616D"))
    out += [text(left, line + 46 + 21 * number, value) for number, value in enumerate(lines)]
    return "".join(out)


def person(x, y, name):
    return (
        f"<circle cx='{x}' cy='{y + 20}' r='20' fill='{NAVY}'/>"
        f"<rect x='{x - 65}' y='{y + 36}' width='130' height='50' rx='18' fill='{NAVY}'/>"
        + text(x, y + 67, name, 18, "#FFFFFF", 700, "middle")
    )


def boundary(x, y, w, h, name):
    return (
        f"<rect x='{x}' y='{y}' width='{w}' height='{h}' rx='14' fill='none' stroke='{GREY}' stroke-width='2' "
        "stroke-dasharray='8 6'/>" + text(x + 18, y + h - 16, name, 17, "#56616D", 600)
    )


def line(points, label="", at=(0, 0), both=False):
    """at: the middle of the label, which covers the line below it."""
    path = "M" + "L".join(f"{x} {y}" for x, y in points)
    start = " marker-start='url(#arrow)'" if both else ""
    drawn = (
        f"<path d='{path}' fill='none' stroke='#5C6670' stroke-width='2' stroke-linejoin='round' "
        f"marker-end='url(#arrow)'{start}/>"
    )
    if not label:
        return drawn
    width = len(label) * 7.6 + 10
    return (
        f"{drawn}<rect x='{at[0] - width / 2}' y='{at[1] - 11}' width='{width}' height='22' fill='#FFFFFF'/>"
        + text(at[0], at[1] + 5, label, 15, "#3A424B", anchor="middle")
    )


def save(name, width, height, title, parts):
    (HERE / f"{name}.svg").write_text(
        f"<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 {width} {height}' width='{width}' height='{height}' "
        f"{FONT} role='img'><title>{escape(title)}</title>"
        "<defs><marker id='arrow' viewBox='0 0 10 10' refX='9' refY='5' markerWidth='7' markerHeight='7' "
        "orient='auto-start-reverse'><path d='M0 0L10 5L0 10z' fill='#5C6670'/></marker></defs>"
        f"<rect width='{width}' height='{height}' rx='12' fill='#FFFFFF'/>" + "".join(parts) + "</svg>\n"
    )


save("c2-containers", 1360, 1090, "Containers of the ticket agent", [
    boundary(30, 170, 960, 890, "Ticket agent [software system]"),
    person(430, 20, "Customer"),
    person(590, 20, "Operator"),
    line([(430, 108), (430, 208)], "sends a ticket", (430, 145)),
    line([(590, 108), (590, 208)], "approves, measures", (590, 145)),
    line([(650, 275), (1068, 275)], "port 3443", (860, 275)),
    line([(510, 342), (510, 428)], "/api", (510, 385)),
    line([(370, 480), (292, 480)]),
    line([(652, 465), (1068, 465)], "traces, prompts", (860, 465), both=True),
    line([(510, 562), (510, 648)], "chat, decisions", (510, 605)),
    line([(370, 535), (320, 535), (320, 935), (368, 935)], "embeddings", (320, 740)),
    line([(1070, 715), (962, 715)], "runs", (1016, 700)),
    line([(830, 648), (830, 535), (652, 535)], "cases", (830, 595)),
    line([(510, 782), (510, 868)], "local/ models", (510, 818)),
    line([(1120, 782), (1120, 812), (690, 812), (690, 740), (652, 740)], "Playground", (900, 812)),
    line([(610, 782), (610, 850), (1200, 850), (1200, 898)], "google/ models", (900, 850)),
    box(370, 210, 280, 130, "proxy", "Caddy, Next.js", ["HTTPS, login,", "pages"], ["caddy", "nextjs", "react"]),
    box(370, 430, 280, 130, "app", "Java, Spring, LangGraph4j", ["API, agent,", "rules"], ["spring", "java", "langgraph"]),
    box(60, 430, 230, 130, "tickets", "SQLite", ["tickets, state"], ["sqlite"], "database"),
    box(370, 650, 280, 130, "litellm", "LiteLLM", ["one gateway to", "all chat models"], ["litellm"]),
    box(370, 870, 280, 130, "ollama", "Ollama, GPU", ["Gemma,", "bge-m3 embeddings"], ["ollama", "gemma", "nvidia"]),
    box(730, 650, 230, 130, "evals", "Python", ["runs evaluation", "cases"], ["python"]),
    box(1070, 210, 260, 570, "Langfuse", "self-hosted system", ["traces, prompts,", "evaluations"], ["langfuse"], "external"),
    box(1070, 900, 260, 130, "Google AI", "external system", ["Gemini,", "decision model"], ["gemini"], "external"),
])

save("c2-langfuse", 1360, 600, "Containers of Langfuse", [
    boundary(290, 20, 1050, 560, "Langfuse [self-hosted system]"),
    line([(230, 215), (308, 215)], "HTTP", (261, 215)),
    line([(560, 185), (620, 185), (620, 115), (688, 115)], "jobs", (650, 98)),
    line([(560, 235), (620, 235), (620, 305), (688, 305)], "events", (655, 288)),
    line([(930, 115), (1000, 115), (1000, 185), (1058, 185)]),
    line([(930, 305), (1000, 305), (1000, 235), (1058, 235)]),
    line([(410, 282), (410, 408)], "prompts, datasets", (410, 345), both=True),
    line([(1185, 282), (1185, 408)], "traces, scores", (1185, 345)),
    line([(1060, 480), (590, 480), (590, 262), (562, 262)], "finished traces, scores", (840, 480)),
    box(20, 150, 210, 130, "clients", "Ticket agent", ["app, evals,", "browser"], ["spring", "python"], "external"),
    box(310, 150, 250, 130, "langfuse-web", "Langfuse", ["UI and API"], ["langfuse"]),
    box(690, 50, 240, 130, "redis", "Redis", ["queue"], ["redis"], "database"),
    box(690, 240, 240, 130, "seaweedfs", "SeaweedFS, S3", ["incoming events"], ["seaweedfs"], "database"),
    box(1060, 150, 260, 130, "langfuse-worker", "Langfuse", ["processing,", "evaluators"], ["langfuse"]),
    box(310, 410, 250, 130, "postgres", "PostgreSQL", ["prompts, datasets,", "accounts"], ["postgresql"], "database"),
    box(1060, 410, 260, 130, "clickhouse", "ClickHouse", ["traces, scores"], ["clickhouse"], "database"),
])
