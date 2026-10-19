"""Generate the three Leaf test PDFs into testdata/.  Run from the repo root:  python -I tools/gen_testpdfs.py

1. leaf-test-1-report.pdf  A 14-page formatted report ("The Honey Bee: a field guide"): embedded Georgia and Calibri
   subsets, nested bookmarks, a printed contents page, internal and external links, tables, a vector chart, a picture,
   justified text, a two-column glossary, footnotes, page numbers, accents and Greek/Cyrillic.
2. leaf-test-2-form.pdf    A 2-page fillable form with text fields, checkboxes, radio buttons, a drop-down and a list box.
3. leaf-test-3-scan.pdf    A 6-page scan-look PDF: JPEG page images with noise, tilt and shadows, no text layer.

Everything is made up; no third-party content. Requires reportlab and Pillow.
"""
import io
import math
import os
import random

from PIL import Image, ImageDraw, ImageFilter, ImageFont
from reportlab.graphics.charts.barcharts import VerticalBarChart
from reportlab.graphics.charts.lineplots import LinePlot
from reportlab.graphics.shapes import Drawing, String
from reportlab.lib import colors
from reportlab.lib.enums import TA_CENTER, TA_JUSTIFY
from reportlab.lib.pagesizes import A4
from reportlab.lib.styles import ParagraphStyle
from reportlab.lib.units import mm
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.pdfgen import canvas as rl_canvas
from reportlab.platypus import (BaseDocTemplate, Frame, FrameBreak, Image as RLImage, KeepTogether, NextPageTemplate,
                                PageBreak, PageTemplate, Paragraph, Spacer, Table, TableStyle)
from reportlab.platypus.tableofcontents import TableOfContents

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "testdata")
os.makedirs(OUT, exist_ok=True)
FONTS = "C:/Windows/Fonts/"
for name, f in [("Georgia", "georgia.ttf"), ("Georgia-Bold", "georgiab.ttf"), ("Georgia-Italic", "georgiai.ttf"),
                ("Calibri", "calibri.ttf"), ("Calibri-Bold", "calibrib.ttf"), ("Calibri-Italic", "calibrii.ttf")]:
    pdfmetrics.registerFont(TTFont(name, FONTS + f))
pdfmetrics.registerFontFamily("Georgia", normal="Georgia", bold="Georgia-Bold", italic="Georgia-Italic", boldItalic="Georgia-Bold")
pdfmetrics.registerFontFamily("Calibri", normal="Calibri", bold="Calibri-Bold", italic="Calibri-Italic", boldItalic="Calibri-Bold")

GREEN = colors.HexColor("#2F7A4A")
INK = colors.HexColor("#22211D")

# ------------------------------------------------------------------ 1. the report
body = ParagraphStyle("body", fontName="Georgia", fontSize=10.5, leading=15.5, alignment=TA_JUSTIFY, spaceAfter=7, textColor=INK)
lead = ParagraphStyle("lead", parent=body, fontName="Georgia-Italic", fontSize=12, leading=18, textColor=GREEN)
h1 = ParagraphStyle("h1", fontName="Calibri-Bold", fontSize=22, leading=27, spaceBefore=4, spaceAfter=10, textColor=GREEN)
h2 = ParagraphStyle("h2", fontName="Calibri-Bold", fontSize=14, leading=18, spaceBefore=10, spaceAfter=5, textColor=INK)
cap = ParagraphStyle("cap", fontName="Calibri-Italic", fontSize=9, leading=12, textColor=colors.HexColor("#5F5B52"), spaceAfter=10)
note = ParagraphStyle("note", fontName="Calibri", fontSize=8.5, leading=11, textColor=colors.HexColor("#5F5B52"))
small = ParagraphStyle("small", parent=body, fontSize=9.5, leading=13.5, alignment=0, spaceAfter=4)
cell = ParagraphStyle("cell", fontName="Calibri", fontSize=9.5, leading=12.5)
cellb = ParagraphStyle("cellb", parent=cell, fontName="Calibri-Bold")
toc1 = ParagraphStyle("toc1", fontName="Calibri-Bold", fontSize=11, leading=18)
toc2 = ParagraphStyle("toc2", fontName="Calibri", fontSize=10, leading=15, leftIndent=18)
title = ParagraphStyle("title", fontName="Calibri-Bold", fontSize=40, leading=46, textColor=GREEN, alignment=TA_CENTER)
subtitle = ParagraphStyle("subtitle", fontName="Georgia-Italic", fontSize=16, leading=22, alignment=TA_CENTER, textColor=INK)


class Report(BaseDocTemplate):
    def __init__(self, path):
        super().__init__(path, pagesize=A4, title="The Honey Bee: a field guide",
                         author="Leaf test files", subject="Test document for Leaf (made-up content)",
                         keywords="test, bees, report", leftMargin=22 * mm, rightMargin=22 * mm, topMargin=22 * mm, bottomMargin=22 * mm)
        w, h = A4
        one = Frame(22 * mm, 22 * mm, w - 44 * mm, h - 44 * mm, id="one")
        gap = 8 * mm
        cw = (w - 44 * mm - gap) / 2
        left = Frame(22 * mm, 22 * mm, cw, h - 44 * mm, id="l", rightPadding=0)
        right = Frame(22 * mm + cw + gap, 22 * mm, cw, h - 44 * mm, id="r", leftPadding=0)
        self.addPageTemplates([
            PageTemplate("cover", [Frame(22 * mm, 22 * mm, w - 44 * mm, h - 44 * mm, id="c")], onPage=self.cover_page),
            PageTemplate("main", [one], onPage=self.page_deco),
            PageTemplate("two", [left, right], onPage=self.page_deco),
        ])
        self._n = 0

    def cover_page(self, c, d):
        w, h = A4
        c.setFillColor(GREEN); c.rect(0, h - 18 * mm, w, 18 * mm, fill=1, stroke=0)
        c.setFillColor(colors.HexColor("#E3EFDF")); c.rect(0, 0, w, 14 * mm, fill=1, stroke=0)

    def page_deco(self, c, d):
        w, h = A4
        c.setFont("Calibri", 8.5); c.setFillColor(colors.HexColor("#5F5B52"))
        c.drawString(22 * mm, h - 14 * mm, "The Honey Bee: a field guide")
        c.drawRightString(w - 22 * mm, h - 14 * mm, "Leaf test document 1 of 3")
        c.setStrokeColor(colors.HexColor("#E3DDD0")); c.line(22 * mm, h - 16 * mm, w - 22 * mm, h - 16 * mm)
        c.drawCentredString(w / 2, 12 * mm, "Page %d" % d.page)

    def afterFlowable(self, f):
        if isinstance(f, Paragraph) and f.style.name in ("h1", "h2"):
            level = 0 if f.style.name == "h1" else 1
            text = f.getPlainText()
            key = "bm" + self.seq.nextf("bm")
            self.canv.bookmarkPage(key)
            self.canv.addOutlineEntry(text, key, level, closed=(level == 0 and False))
            self.notify("TOCEntry", (level, text, self.page, key))


def drawing_bars():
    d = Drawing(430, 190)
    data = [(1, 2, 3, 5, 9, 14, 20, 24, 22, 14, 6, 2)]
    c = VerticalBarChart()
    c.x, c.y, c.width, c.height = 40, 30, 370, 130
    c.data = data
    c.categoryAxis.categoryNames = "J F M A M J J A S O N D".split()
    c.categoryAxis.labels.fontName = "Calibri"
    c.valueAxis.labels.fontName = "Calibri"
    c.valueAxis.valueMin, c.valueAxis.valueMax, c.valueAxis.valueStep = 0, 30, 5
    c.bars[0].fillColor = GREEN
    c.bars[0].strokeColor = None
    d.add(c)
    d.add(String(40, 172, "Colony size through the year (thousands of bees, temperate climate)", fontName="Calibri-Bold", fontSize=9.5))
    return d


def drawing_lines():
    d = Drawing(430, 190)
    lp = LinePlot()
    lp.x, lp.y, lp.width, lp.height = 40, 30, 370, 130
    lp.data = [
        [(0, 0), (3, 0), (9, 8), (16, 18), (21, 26), (30, 38), (42, 0)],
        [(0, 0), (4, 0), (10, 14), (21, 24), (30, 30), (45, 18), (60, 6)],
    ]
    lp.lines[0].strokeColor = GREEN; lp.lines[0].strokeWidth = 2
    lp.lines[1].strokeColor = colors.HexColor("#B4372B"); lp.lines[1].strokeWidth = 2
    lp.xValueAxis.valueMin, lp.xValueAxis.valueMax = 0, 60
    lp.yValueAxis.valueMin, lp.yValueAxis.valueMax = 0, 40
    lp.xValueAxis.labels.fontName = lp.yValueAxis.labels.fontName = "Calibri"
    d.add(lp)
    d.add(String(40, 172, "Illustrative: tasks change with age (green: nursing, red: foraging)", fontName="Calibri-Bold", fontSize=9.5))
    return d


def make_picture(path):
    """A synthetic 'photo': sky gradient, hills, a sun and a hive; JPEG so the PDF holds a real DCT image."""
    w, h = 1400, 700
    im = Image.new("RGB", (w, h))
    px = im.load()
    for y in range(h):
        for x in range(w):
            t = y / h
            px[x, y] = (int(150 + 90 * t), int(200 + 40 * t), int(240 - 40 * t))
    d = ImageDraw.Draw(im)
    d.ellipse((1050, 70, 1190, 210), fill=(255, 236, 140))
    for i, (col, base, amp) in enumerate([((120, 170, 110), 430, 50), ((80, 140, 80), 500, 40), ((55, 110, 60), 580, 30)]):
        pts = [(0, h)] + [(x, base + amp * math.sin(x / (170 - i * 30) + i)) for x in range(0, w + 20, 20)] + [(w, h)]
        d.polygon(pts, fill=col)
    for k, x0 in enumerate((260, 380, 500)):
        d.rectangle((x0, 520, x0 + 90, 600), fill=(245, 245, 235), outline=(90, 90, 80), width=3)
        d.rectangle((x0 - 6, 505, x0 + 96, 522), fill=(200, 150, 70), outline=(90, 70, 40), width=3)
        d.ellipse((x0 + 33, 560, x0 + 57, 582), fill=(30, 30, 30))
    rnd = random.Random(7)
    for _ in range(40):
        x, y = rnd.randint(150, 900), rnd.randint(380, 520)
        d.ellipse((x, y, x + 9, y + 6), fill=(240, 190, 30)); d.line((x + 2, y, x + 2, y + 6), fill=(30, 30, 30))
    im = im.filter(ImageFilter.GaussianBlur(0.8))
    im.save(path, "JPEG", quality=85)


def P(t, s=body):
    return Paragraph(t, s)


def build_report(path):
    pic = os.path.join(OUT, "_pic.jpg")
    make_picture(pic)
    doc = Report(path)
    toc = TableOfContents()
    toc.levelStyles = [toc1, toc2]
    s = []
    # cover
    s += [Spacer(1, 70 * mm), P("The Honey Bee", title), Spacer(1, 6 * mm), P("a field guide to the colony, the year and the hive", subtitle),
          Spacer(1, 40 * mm), P("<font name='Calibri' size='11'>Test document for Leaf. Every fact here is real but simplified; the "
                                "document exists to exercise reading, search, bookmarks, editing, forms of text, tables and printing.</font>",
                                ParagraphStyle("c", parent=subtitle, fontName="Calibri", fontSize=11, leading=16)),
          NextPageTemplate("main"), PageBreak()]
    # contents
    s += [P("Contents", h1), toc, PageBreak()]
    # 1 introduction
    s += [P("<a name='intro'/>1. Introduction", h1),
          P("Bees are flying insects closely related to wasps and ants, known for their role in pollination and, in the case of the "
            "best-known bee species, the western honey bee <i>Apis mellifera</i>, for producing honey and beeswax. More than twenty "
            "thousand bee species are known, from solitary mason bees that nest in hollow stems to bumble bees that live in small "
            "annual colonies. Only a handful of species keep the large, perennial colonies that give the honey bee its fame.", lead),
          P("This guide follows one honey bee colony through a year. It explains who lives in the hive and what each of them does "
            "(section 2), how a bee develops from an egg (section 3), how foragers find food and tell their sisters where it is "
            "(section 4), how the colony changes with the seasons (section 5), how beekeepers work with it (section 6) and what "
            "threatens it (section 7). A glossary closes the guide, and an appendix lists the word for \u201cbee\u201d in a few languages "
            "so that the document contains accented, Greek and Cyrillic letters.<super>1</super>"),
          P("Numbers in this guide are typical values for a healthy colony in a temperate climate. Real colonies vary widely with "
            "breed, weather, forage and management, so treat every figure as a rough guide rather than a rule. When the guide says "
            "\u201cabout\u201d it means it."),
          P("Jump to the <a href='#threats' color='#2F7A4A'><u>threats section</u></a> or visit the "
            "<a href='https://www.example.org/bees' color='#2F7A4A'><u>example.org bee page</u></a> (a made-up address kept here to test external links).", small),
          P("<super>1</super> Footnote: language names and spellings in the appendix are for testing text rendering, not a linguistic reference.", note),
          Spacer(1, 6 * mm), RLImage(pic, width=150 * mm, height=75 * mm),
          P("Figure 1. A made-up illustration: three hives on a hillside (a generated JPEG image, used to test image rendering and compression).", cap),
          PageBreak()]
    # 2 colony
    castes = [[P("Caste", cellb), P("Typical number", cellb), P("Main jobs", cellb), P("Typical life span", cellb)],
              [P("Queen", cell), P("1", cell), P("Lays eggs (up to about 2,000 a day at peak); her scent holds the colony together", cell), P("2 to 5 years", cell)],
              [P("Worker", cell), P("20,000 to 60,000", cell), P("Clean, nurse, build comb, guard, forage, make honey", cell), P("5 to 6 weeks in summer; months in winter", cell)],
              [P("Drone", cell), P("0 to 2,000", cell), P("Mate with queens from other colonies", cell), P("A few weeks; evicted in autumn", cell)]]
    t = Table(castes, colWidths=[24 * mm, 32 * mm, 70 * mm, 40 * mm], repeatRows=1)
    t.setStyle(TableStyle([("BACKGROUND", (0, 0), (-1, 0), colors.HexColor("#E3EFDF")), ("GRID", (0, 0), (-1, -1), 0.5, colors.HexColor("#E3DDD0")),
                           ("VALIGN", (0, 0), (-1, -1), "TOP"), ("ROWBACKGROUNDS", (0, 1), (-1, -1), [colors.white, colors.HexColor("#F7F4EC")]),
                           ("TOPPADDING", (0, 0), (-1, -1), 4), ("BOTTOMPADDING", (0, 0), (-1, -1), 4)]))
    s += [P("<a name='colony'/>2. The colony", h1),
          P("A honey bee colony is a single family of one queen, tens of thousands of her daughters (the workers) and, in the "
            "warm months, a few hundred to a couple of thousand sons (the drones). No individual can survive for long alone; "
            "the unit that lives, reproduces and overwinters is the colony itself, which is why beekeepers and biologists "
            "sometimes call it a superorganism."),
          P("The queen", h2),
          P("The queen is the only fully fertile female. After a mating flight early in her life, during which she mates with "
            "ten or more drones, she stores their sperm for the rest of her life and uses it to fertilise the eggs she lays. "
            "Fertilised eggs become females (workers or new queens); unfertilised eggs become drones. A queen is fed and "
            "groomed by attendants, and the chemical signal she gives off, the queen substance, tells the workers that she "
            "is present and well. When the signal fades, workers begin raising a replacement."),
          P("Workers", h2),
          P("Workers do almost everything else, and their jobs change with age. Young workers clean cells and feed larvae; "
            "middle-aged workers build wax comb, receive nectar and guard the entrance; the oldest workers fly out to forage "
            "for nectar, pollen, water and propolis. The order is a tendency, not a rigid timetable: if the colony loses its "
            "foragers, young bees can start foraging early."),
          P("Drones", h2),
          P("Drones do not forage, sting or clean. Their one job is to mate with queens from other colonies, which they do in "
            "congregation areas high above the ground. In autumn, when food is scarce, workers stop feeding them and push "
            "them out of the hive."),
          KeepTogether([P("Table 1. The three castes of a honey bee colony.", cap), t]), Spacer(1, 4 * mm),
          P("The numbers in table 1 change with the season. Section 5 shows how the worker population grows from a few thousand "
            "in early spring to a peak in midsummer and shrinks again before winter."),
          PageBreak()]
    # 3 life cycle
    dev = [[P("Stage", cellb), P("Worker", cellb), P("Queen", cellb), P("Drone", cellb)],
           [P("Egg", cell), P("3 days", cell), P("3 days", cell), P("3 days", cell)],
           [P("Larva", cell), P("6 days", cell), P("5.5 days", cell), P("6.5 days", cell)],
           [P("Pupa (capped cell)", cell), P("12 days", cell), P("7.5 days", cell), P("14.5 days", cell)],
           [P("Total to emerge", cellb), P("21 days", cellb), P("16 days", cellb), P("24 days", cellb)]]
    t2 = Table(dev, colWidths=[46 * mm, 30 * mm, 30 * mm, 30 * mm])
    t2.setStyle(TableStyle([("BACKGROUND", (0, 0), (-1, 0), colors.HexColor("#E3EFDF")), ("GRID", (0, 0), (-1, -1), 0.5, colors.HexColor("#E3DDD0")),
                            ("BACKGROUND", (0, -1), (-1, -1), colors.HexColor("#F6EBD3")), ("TOPPADDING", (0, 0), (-1, -1), 4), ("BOTTOMPADDING", (0, 0), (-1, -1), 4)]))
    s += [P("3. Life cycle", h1),
          P("A honey bee develops through complete metamorphosis: egg, larva, pupa, adult. The queen lays one egg in the base "
            "of each wax cell. Three days later it hatches into a tiny white larva that is fed by nurse bees, first on royal "
            "jelly and then, for workers and drones, on a mixture of honey and pollen called bee bread. Nurse bees visit each "
            "larva over a thousand times a day."),
          P("When the larva is full-grown, workers seal the cell with a porous wax cap. Inside, the larva spins a thin cocoon and "
            "pupates; over about twelve days (for a worker) the body is rebuilt into an adult. The new bee chews through the "
            "cap and joins the colony. Table 2 gives the typical timings."),
          P("Why queens develop faster", h2),
          P("A larva destined to be a queen is fed royal jelly throughout its life in a larger, peanut-shaped cell. The rich "
            "diet speeds growth, so a queen emerges after about sixteen days, five days before a worker. This head start matters: "
            "the first queen to emerge usually kills her rivals before they hatch."),
          KeepTogether([P("Table 2. Typical development times, in days.", cap), t2]), Spacer(1, 5 * mm),
          drawing_lines(), P("Figure 2. A vector line chart (drawn as PDF graphics, not an image): useful for testing zoom, which should stay sharp.", cap),
          PageBreak()]
    # 4 foraging
    s += [P("4. Foraging and the waggle dance", h1),
          P("A forager may visit several hundred flowers on one trip, sipping nectar into a special stomach called the crop and "
            "packing pollen into baskets on her hind legs. A full load of nectar can be nearly half her own body weight. Back at "
            "the hive she passes the nectar to a receiver bee, who deposits it in a cell and fans it until most of the water "
            "has evaporated, leaving honey."),
          P("When a forager finds an especially good patch of flowers she returns and dances on the vertical surface of the comb. "
            "Karl von Frisch, who decoded this behaviour in the 1940s and received a Nobel Prize for it in 1973, called it the "
            "waggle dance. Its two parts carry two pieces of information:"),
          P("\u2022&nbsp;&nbsp;<b>Direction.</b> The angle of the straight \u201cwaggle run\u201d relative to vertical is the angle of the "
            "food relative to the sun. A run straight up means: fly toward the sun.", small),
          P("\u2022&nbsp;&nbsp;<b>Distance.</b> The longer the waggle run lasts, the farther away the food is; roughly one second of "
            "waggling per kilometre.", small),
          P("\u2022&nbsp;&nbsp;<b>Quality.</b> The more vigorous and the longer the dance, the better the source.", small),
          P("Other bees follow the dancer, touching her with their antennae, and then fly out to find the flowers by scent and "
            "by the directions they have learned. Colonies use the dance to choose swarm nesting sites as well as food."),
          P("What a forager carries", h2),
          P("Nectar, pollen, water and propolis (a sticky resin used to seal cracks). Which one she fetches depends on what the "
            "colony needs at that moment: on a hot day more bees fetch water, which they spread in the hive and fan to cool it."),
          PageBreak()]
    # 5 seasons
    s += [P("5. The hive through the year", h1),
          P("The colony\u2019s size follows the seasons. The chart shows a typical temperate-climate pattern.", body),
          drawing_bars(), P("Figure 3. Typical colony size by month. Another vector chart with text labels set in an embedded font.", cap),
          P("Spring", h2),
          P("As days lengthen and the first pollen arrives, the queen increases her laying and the colony grows quickly. "
            "Drone brood appears. If the hive is crowded the colony prepares to swarm: it raises new queens, and the old queen "
            "leaves with about half the workers to found a new home."),
          P("Summer", h2),
          P("The population peaks and foragers bring in the main nectar flow. The brood nest is kept at a steady 34 to 35 \u00b0C "
            "(about 94 \u00b0F) by bees that shiver their flight muscles to warm it or fan their wings to cool it."),
          P("Autumn and winter", h2),
          P("Laying slows and stops, drones are evicted, and the colony stores as much honey as it can. In winter the workers form a "
            "cluster around the queen, rotating from the cold outside to the warm centre and shivering to stay at about 20 \u00b0C in "
            "the middle of the ball. A colony needs roughly 15 to 25 kilograms of honey to last a temperate winter."),
          PageBreak()]
    # 6 beekeeping
    tools = [[P("Tool", cellb), P("What it is for", cellb), P("Notes", cellb)],
             [P("Hive tool", cell), P("Prising apart boxes and frames glued with propolis", cell), P("The beekeeper\u2019s most used tool", cell)],
             [P("Smoker", cell), P("Calming the colony by masking alarm pheromone", cell), P("Burn cool, clean fuel such as untreated burlap", cell)],
             [P("Veil and suit", cell), P("Protection from stings", cell), P("Light colours are calmer than dark ones", cell)],
             [P("Frame feeder", cell), P("Giving sugar syrup when forage is short", cell), P("Use 1:1 in spring, 2:1 in autumn", cell)],
             [P("Queen excluder", cell), P("Keeping the queen out of the honey boxes", cell), P("A grid the workers can pass but the queen cannot", cell)]]
    t3 = Table(tools, colWidths=[30 * mm, 70 * mm, 66 * mm], repeatRows=1)
    t3.setStyle(TableStyle([("BACKGROUND", (0, 0), (-1, 0), colors.HexColor("#E3EFDF")), ("GRID", (0, 0), (-1, -1), 0.5, colors.HexColor("#E3DDD0")),
                            ("VALIGN", (0, 0), (-1, -1), "TOP"), ("TOPPADDING", (0, 0), (-1, -1), 4), ("BOTTOMPADDING", (0, 0), (-1, -1), 4)]))
    s += [P("6. Beekeeping basics", h1),
          P("Beekeeping, or apiculture, means keeping colonies in man-made hives so that the honey, wax and pollination services they "
            "offer can be used. Modern hives are stacks of boxes holding removable wooden frames. Because the bees build their comb "
            "on the frames, the beekeeper can lift out any frame to inspect it without destroying the comb."),
          P("A new beekeeper is usually advised to join a local association, to start with two colonies rather than one (so that "
            "one can help the other), and to inspect each colony about once a week in the active season. An inspection looks for "
            "the queen or fresh eggs, for a healthy pattern of capped brood, for enough stores, and for signs of disease."),
          KeepTogether([P("Table 3. Basic equipment.", cap), t3]), Spacer(1, 5 * mm),
          P("How honey is harvested", h2),
          P("Frames of honey are taken once the bees have capped most of the cells with wax, a sign that the moisture content is low "
            "enough (below about 18%) for the honey to keep. The cappings are cut off, the frames are spun in an extractor, and the "
            "honey is strained and bottled. The empty frames go back to the bees to refill."),
          PageBreak()]
    # 7 threats
    s += [P("<a name='threats'/>7. Threats", h1),
          P("Honey bee colonies face pressure from several directions at once, and the combination matters more than any single "
            "factor."),
          P("Varroa mites", h2),
          P("<i>Varroa destructor</i> is a parasitic mite that feeds on developing and adult bees and spreads viruses. It reached "
            "most of the world\u2019s beekeeping regions during the twentieth century and is now regarded as the single biggest "
            "threat to managed colonies. Without monitoring and treatment, an infested colony commonly collapses within two or three years."),
          P("Loss of forage", h2),
          P("Intensive farming, tidy gardens and development reduce the variety and supply of flowers. A colony with poor or "
            "monotonous forage is weaker and more prone to disease."),
          P("Pesticides, disease and weather", h2),
          P("Some insecticides harm bees even in small doses, notably when sprayed on flowering crops. Foulbrood (bacterial) "
            "and nosema (a gut parasite) are among the diseases beekeepers watch for. Wet springs and long winters can starve "
            "colonies that were healthy in autumn."),
          P("What helps", h2),
          P("Planting a succession of flowers from early spring to autumn, leaving some wild corners, choosing bee-safe products "
            "and timing any spraying for the evening after bees have stopped flying, and (for beekeepers) monitoring varroa and "
            "keeping good records all make a difference."),
          NextPageTemplate("two"), PageBreak()]
    # 8 glossary (two columns)
    gl = [("Apiary", "a place where hives are kept."), ("Bee bread", "pollen mixed with honey and stored in cells as food for larvae."),
          ("Brood", "the eggs, larvae and pupae of the colony."), ("Capping", "the wax seal over a cell of honey or pupa."),
          ("Cluster", "the tight ball that bees form to keep warm in winter."), ("Comb", "the hexagonal wax cells in which bees raise brood and store food."),
          ("Crop", "the honey stomach in which a forager carries nectar."), ("Drone", "a male honey bee."),
          ("Extractor", "a machine that spins honey out of frames."), ("Frame", "a wooden rectangle that holds the comb in a modern hive."),
          ("Nectar", "the sugary liquid flowers make to attract pollinators."), ("Propolis", "a sticky resin bees collect from trees and use as glue."),
          ("Royal jelly", "a protein-rich secretion fed to young larvae and to queens."), ("Swarm", "the old queen and part of the colony leaving to found a new nest."),
          ("Waggle dance", "a figure-of-eight dance that tells other foragers where food is."), ("Worker", "a female bee that does the work of the colony.")]
    s += [P("8. Glossary", h1), FrameBreak() if False else Spacer(1, 1)]
    for term, text in gl * 2:  # twice, so the two columns fill and flow to a second page
        s.append(P("<b>%s</b>: %s" % (term, text), small))
    s += [NextPageTemplate("main"), PageBreak()]
    # appendix
    names = [[P("Language", cellb), P("Word for \u201cbee\u201d", cellb), P("Honey", cellb)],
             [P("English", cell), P("bee", cell), P("honey", cell)], [P("French", cell), P("abeille", cell), P("miel", cell)],
             [P("Spanish", cell), P("abeja", cell), P("miel", cell)], [P("German", cell), P("Biene", cell), P("Honig", cell)],
             [P("Swahili", cell), P("nyuki", cell), P("asali", cell)], [P("Greek", cell), P("\u03bc\u03ad\u03bb\u03b9\u03c3\u03c3\u03b1", cell), P("\u03bc\u03ad\u03bb\u03b9", cell)],
             [P("Russian", cell), P("\u043f\u0447\u0435\u043b\u0430", cell), P("\u043c\u0451\u0434", cell)], [P("Polish", cell), P("pszczo\u0142a", cell), P("mi\u00f3d", cell)],
             [P("Czech", cell), P("v\u010dela", cell), P("med", cell)], [P("Turkish", cell), P("ar\u0131", cell), P("bal", cell)]]
    t4 = Table(names, colWidths=[40 * mm, 55 * mm, 45 * mm])
    t4.setStyle(TableStyle([("BACKGROUND", (0, 0), (-1, 0), colors.HexColor("#E3EFDF")), ("GRID", (0, 0), (-1, -1), 0.5, colors.HexColor("#E3DDD0")),
                            ("TOPPADDING", (0, 0), (-1, -1), 4), ("BOTTOMPADDING", (0, 0), (-1, -1), 4)]))
    s += [P("Appendix: the word for \u201cbee\u201d", h1),
          P("This table contains accented Latin letters, Greek and Cyrillic, to check that text in an embedded font is displayed, "
            "searched and edited correctly. Try searching for \u201cpszczo\u0142a\u201d, \u201c\u043f\u0447\u0435\u043b\u0430\u201d and \u201cabeille\u201d."),
          t4, Spacer(1, 6 * mm),
          P("Edit-test lines", h2),
          P("Change one word in each line, then save a copy and check the rest of the line did not move: "
            "<b>The quick brown fox jumps over the lazy dog.</b> <i>Sphinx of black quartz, judge my vow.</i> "
            "Numbers and symbols: 1,234.56 \u2014 \u20ac45 \u2014 50% \u2014 A&amp;B \u2014 fi fl ffi (ligature letters).", small),
          P("Long line to test layout: the quick brown fox jumps over the lazy dog while a bee carries nectar across the meadow, "
            "back to a hive on the hillside, where a worker waits to receive it and a nurse is feeding the youngest larvae.", small)]
    doc.multiBuild(s)
    os.remove(pic)


# ------------------------------------------------------------------ 2. the form
def build_form(path):
    c = rl_canvas.Canvas(path, pagesize=A4)
    c.setTitle("Greenway Allotment Society: membership application")
    c.setAuthor("Leaf test files")
    w, h = A4
    f = c.acroForm

    def header(t, sub):
        c.setFillColor(GREEN); c.rect(0, h - 28 * mm, w, 28 * mm, fill=1, stroke=0)
        c.setFillColor(colors.white); c.setFont("Calibri-Bold", 22); c.drawString(20 * mm, h - 15 * mm, t)
        c.setFont("Calibri", 11); c.drawString(20 * mm, h - 22 * mm, sub)
        c.setFillColor(INK)

    def label(x, y, t):
        c.setFont("Calibri", 10); c.setFillColor(INK); c.drawString(x, y, t)

    header("Greenway Allotment Society", "Membership application (a fictional form for testing Leaf)")
    y = h - 42 * mm
    label(20 * mm, y, "Please fill in every field. Fields marked * are required.")
    y -= 12 * mm
    for name, text, val in [("full_name", "Full name *", "Amina Wanjiru"), ("email", "Email address *", ""), ("phone", "Phone", "+254 700 000 000"),
                            ("street", "Street address", ""), ("city", "Town or city", "Nairobi")]:
        label(20 * mm, y + 4 * mm, text)
        f.textfield(name=name, tooltip=text, x=20 * mm, y=y - 6 * mm, width=170 * mm, height=8 * mm, value=val, borderStyle="solid",
                    borderColor=colors.HexColor("#8A8478"), fillColor=colors.white, textColor=INK, fontName="Helvetica", fontSize=11)
        y -= 17 * mm
    label(20 * mm, y + 4 * mm, "Plot size")
    f.choice(name="plot_size", tooltip="Plot size", value="Half plot (125 m2)", x=20 * mm, y=y - 6 * mm, width=80 * mm, height=8 * mm,
             options=["Quarter plot (62 m2)", "Half plot (125 m2)", "Full plot (250 m2)"], fieldFlags="combo", borderStyle="solid",
             borderColor=colors.HexColor("#8A8478"), fillColor=colors.white, textColor=INK, fontSize=10)
    label(110 * mm, y + 4 * mm, "Start date (dd/mm/yyyy)")
    f.textfield(name="start_date", tooltip="Start date", x=110 * mm, y=y - 6 * mm, width=45 * mm, height=8 * mm, value="", borderStyle="solid",
                borderColor=colors.HexColor("#8A8478"), fillColor=colors.white, textColor=INK, fontSize=11)
    y -= 20 * mm
    label(20 * mm, y + 4 * mm, "What will you grow? (tick all that apply)")
    for i, (n, t) in enumerate([("veg", "Vegetables"), ("fruit", "Fruit"), ("flowers", "Flowers"), ("herbs", "Herbs"), ("bees", "I would like to keep bees")]):
        cx = 20 * mm + (i % 3) * 58 * mm
        cy = y - 6 * mm - (i // 3) * 8 * mm
        f.checkbox(name=n, tooltip=t, x=cx, y=cy, size=5 * mm, buttonStyle="check", borderColor=colors.HexColor("#8A8478"), fillColor=colors.white,
                   textColor=GREEN, checked=(n in ("veg", "herbs")))
        label(cx + 7 * mm, cy + 1.2 * mm, t)
    y -= 30 * mm
    label(20 * mm, y + 4 * mm, "How did you hear about us?")
    for i, t in enumerate(["A friend", "A poster", "The website", "Other"]):
        cx = 20 * mm + i * 42 * mm
        f.radio(name="heard", tooltip=t, value=t, selected=(t == "A poster"), x=cx, y=y - 6 * mm, size=5 * mm, buttonStyle="circle",
                borderColor=colors.HexColor("#8A8478"), fillColor=colors.white, textColor=GREEN)
        label(cx + 7 * mm, y - 4.8 * mm, t)
    y -= 22 * mm
    label(20 * mm, y + 4 * mm, "Tell us a little about your gardening experience")
    f.textfield(name="experience", tooltip="Experience", x=20 * mm, y=y - 36 * mm, width=170 * mm, height=38 * mm, value="", borderStyle="solid",
                borderColor=colors.HexColor("#8A8478"), fillColor=colors.white, textColor=INK, fontSize=11, fieldFlags="multiline")
    c.setFont("Calibri", 9); c.setFillColor(colors.HexColor("#5F5B52"))
    c.drawString(20 * mm, 18 * mm, "Page 1 of 2. Continue on the next page.")
    c.showPage()

    header("Greenway Allotment Society", "Membership application, page 2")
    y = h - 42 * mm
    label(20 * mm, y, "Agreements")
    y -= 10 * mm
    for n, t in [("agree_rules", "I have read and will follow the allotment rules."), ("agree_water", "I will use hosepipes only between 6 pm and 9 am."),
                 ("agree_photo", "The society may use photographs of my plot in its newsletter.")]:
        f.checkbox(name=n, tooltip=t, x=20 * mm, y=y - 1 * mm, size=5 * mm, buttonStyle="check", borderColor=colors.HexColor("#8A8478"),
                   fillColor=colors.white, textColor=GREEN)
        label(28 * mm, y + 0.5 * mm, t)
        y -= 10 * mm
    y -= 4 * mm
    label(20 * mm, y, "Tools you can share with neighbours (pick one or more)")
    f.choice(name="tools", tooltip="Shareable tools", value=["Wheelbarrow"], x=20 * mm, y=y - 36 * mm, width=80 * mm, height=32 * mm,
             options=["Spade", "Fork", "Rake", "Wheelbarrow", "Hoe", "Shears", "Watering can"], fieldFlags="multiSelect", borderStyle="solid",
             borderColor=colors.HexColor("#8A8478"), fillColor=colors.white, textColor=INK, fontSize=10)
    y -= 50 * mm
    label(20 * mm, y, "Signature (type your name) *")
    f.textfield(name="signature_name", tooltip="Typed signature", x=20 * mm, y=y - 12 * mm, width=100 * mm, height=9 * mm, value="", borderStyle="underlined",
                borderColor=colors.HexColor("#22211D"), fillColor=colors.white, textColor=INK, fontName="Helvetica-Oblique", fontSize=14)
    label(130 * mm, y, "Date")
    f.textfield(name="sign_date", tooltip="Signature date", x=130 * mm, y=y - 12 * mm, width=45 * mm, height=9 * mm, value="", borderStyle="underlined",
                borderColor=colors.HexColor("#22211D"), fillColor=colors.white, textColor=INK, fontSize=11)
    y -= 34 * mm
    c.setFillColor(colors.HexColor("#F6EBD3")); c.roundRect(20 * mm, y - 24 * mm, 170 * mm, 28 * mm, 3 * mm, fill=1, stroke=0)
    c.setFillColor(INK); c.setFont("Calibri-Bold", 10); c.drawString(25 * mm, y - 2 * mm, "For office use only")
    c.setFont("Calibri", 10)
    c.drawString(25 * mm, y - 10 * mm, "Received: ____ / ____ / ________      Plot number: ________      Fee paid:  [ ] yes  [ ] no")
    c.drawString(25 * mm, y - 18 * mm, "This text is part of the page, not a field, so it can be edited as text.")
    c.setFont("Calibri", 9); c.setFillColor(colors.HexColor("#5F5B52"))
    c.drawString(20 * mm, 18 * mm, "Page 2 of 2. Leaf test document 2 of 3 (made-up form).")
    c.save()


# ------------------------------------------------------------------ 3. the scan
def build_scan(path):
    rnd = random.Random(2026)
    W, H = 1654, 2339  # A4 at 200 dpi
    try:
        mono = ImageFont.truetype(FONTS + "cour.ttf", 34)
        monob = ImageFont.truetype(FONTS + "courbd.ttf", 38)
        big = ImageFont.truetype(FONTS + "courbd.ttf", 52)
        hand = ImageFont.truetype(FONTS + "segoesc.ttf", 40)
    except OSError:
        mono = monob = big = hand = ImageFont.load_default()

    pages_text = [
        ("LETTER", [
            "Greenway Allotment Society", "14 Orchard Lane", "Millbrook", "", "12 March 2024", "",
            "Dear Ms Wanjiru,", "",
            "Thank you for your application for a half plot on", "the southern terrace. The committee met on Tuesday",
            "and is pleased to offer you plot 14, which has a", "south-facing wall and a standpipe within ten metres.", "",
            "Please note the following before you start:", "",
            "  1. Hosepipes may be used only between 6 pm and 9 am.",
            "  2. Structures such as sheds, cold frames and water",
            "     butts may be placed on the plot provided they do",
            "     not exceed two metres in height.",
            "  3. Selling produce from the plot requires written",
            "     consent from the association.", "",
            "The annual fee of 45 euros is due by 1 April.", "", "Yours sincerely,", "", "", "R. Okafor", "Secretary"]),
        ("RECEIPT", [
            "GREENWAY GARDEN CENTRE", "Unit 3, Mill Road", "Tel 020 7946 0000", "-" * 44, "Date 02/04/2024      Till 2      Cashier A",
            "-" * 44, "Compost 40 L            x2        13.98", "Seed potatoes 2 kg      x1         4.50", "Bamboo canes (20)      x1         3.25",
            "Twine                 x1         1.99", "Hand fork             x1         8.75", "Watering can 10 L     x1        11.00",
            "-" * 44, "SUBTOTAL                          43.47", "VAT 20%                            7.25", "TOTAL                             50.72",
            "-" * 44, "CARD ****  4821                  50.72", "", "Thank you for shopping with us", "Returns within 28 days with receipt"]),
        ("RECIPE", [
            "Allotment Beetroot Chutney", "", "Makes about 4 jars.  Keeps for a year.", "",
            "1 kg raw beetroot, peeled and grated", "500 g apples, peeled and chopped", "500 g onions, finely chopped",
            "500 ml malt vinegar", "300 g soft brown sugar", "1 tsp salt     2 tsp ground ginger", "", "Method", "",
            "Put everything in a large pan. Bring slowly to the", "boil, stirring until the sugar dissolves. Simmer for",
            "about 45 minutes until thick, stirring often so it", "does not catch. Pour into hot sterilised jars,", "cover and label.", "",
            "Note in margin: use less sugar next year!"]),
        ("TABLE", [
            "PLOT WATER USAGE, MAY", "", "Plot   Week1   Week2   Week3   Week4   Total", "-" * 48, "  1      120     135     150     110     515",
            "  2       80      95     100      90     365", "  3      200     210     190     220     820", "  4       60      70      65      55     250",
            "  5      140     150     160     145     595", "  6       95     100     105      90     390", "  7      175     180     170     185     710",
            "-" * 48, "Total   870     940     940     895    3645", "", "Litres per plot; readings taken on Sunday mornings.",
            "Plot 3 is well above the others: check for a leak."]),
        ("NOTICE", [
            "NOTICE TO ALL PLOT HOLDERS", "", "WORK DAY  Saturday 18 May  10 am", "", "We will be:", "  - clearing the main path",
            "  - repairing the west fence", "  - emptying the compost bays", "  - painting the tool shed", "",
            "Tea and cake provided.", "Please bring gloves and a spade.", "", "Anyone unable to attend should tell the", "secretary beforehand.", "",
            "Plots not worked for six months may be reassigned."]),
        ("MIXED", [
            "Minutes of the committee meeting", "", "Present: R. Okafor (chair), A. Wanjiru, T. Mwangi, S. Patel", "Apologies: none", "",
            "1. Minutes of the last meeting were agreed.", "2. The treasurer reported a balance of 1,840 euros.",
            "3. The fence repair was quoted at 620 euros;", "   the committee agreed to proceed.", "4. Plot 9 is vacant; two people are waiting.",
            "5. Any other business: the bee-keeping proposal", "   will be discussed at the next meeting.", "", "Meeting closed at 8.35 pm.", "",
            "Next meeting: first Tuesday of next month."]),
    ]
    images = []
    for n, (kind, lines) in enumerate(pages_text):
        paper = Image.new("RGB", (W, H), (236, 232, 220))
        px = paper.load()
        # uneven lighting: a soft gradient, brighter near the middle
        grad = Image.radial_gradient("L").resize((W, H))
        paper = Image.composite(Image.new("RGB", (W, H), (248, 245, 236)), paper, grad.point(lambda v: 255 - v))
        d = ImageDraw.Draw(paper)
        y = 190
        for i, line in enumerate(lines):
            font = big if (i == 0 and kind in ("RECEIPT", "RECIPE", "TABLE", "NOTICE", "LETTER", "MIXED")) else mono
            if i == 0 and kind in ("RECEIPT", "NOTICE"):
                font = big
            d.text((170 + rnd.randint(-2, 2), y), line, font=font, fill=(34 + rnd.randint(0, 25),) * 3)
            y += 62 if font is mono else 80
        if kind == "RECIPE":
            d.text((170, y + 40), "less sugar!", font=hand, fill=(40, 60, 150))
            d.line((160, y + 95, 470, y + 100), fill=(40, 60, 150), width=3)
        if kind == "MIXED":
            d.rounded_rectangle((1050, 1700, 1520, 1950), 18, outline=(170, 40, 40), width=8)
            d.text((1110, 1745), "APPROVED", font=big, fill=(170, 40, 40))
            d.text((1100, 1840), "R. Okafor 14/05", font=hand, fill=(170, 40, 40))
        # staple holes / punch marks on the left for realism
        for yy in (300, 1170, 2040):
            d.ellipse((60, yy, 100, yy + 40), fill=(200, 196, 186), outline=(150, 146, 136), width=3)
        # film grain and specks
        noise = Image.effect_noise((W, H), 18).convert("RGB")
        paper = Image.blend(paper, noise, 0.07)
        d = ImageDraw.Draw(paper)
        for _ in range(260):
            x, yy, r = rnd.randint(0, W), rnd.randint(0, H), rnd.randint(1, 3)
            d.ellipse((x, yy, x + r, yy + r), fill=(120, 116, 108))
        # slight tilt, as if fed crookedly, and a dark scanner edge
        ang = rnd.uniform(-0.9, 0.9)
        paper = paper.rotate(ang, resample=Image.BICUBIC, expand=False, fillcolor=(40, 40, 40))
        paper = paper.filter(ImageFilter.GaussianBlur(0.7))
        images.append(paper)
    images[0].save(path, "PDF", save_all=True, append_images=images[1:], resolution=200.0, quality=62,
                   title="Greenway Allotment Society: scanned papers", author="Leaf test files")


if __name__ == "__main__":
    build_report(os.path.join(OUT, "leaf-test-1-report.pdf"))
    build_form(os.path.join(OUT, "leaf-test-2-form.pdf"))
    build_scan(os.path.join(OUT, "leaf-test-3-scan.pdf"))
    for f in sorted(os.listdir(OUT)):
        if f.endswith(".pdf"):
            print(f, round(os.path.getsize(os.path.join(OUT, f)) / 1024), "KB")
