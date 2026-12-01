# Builds ../app/index.html from page.html with the libraries inlined (the app works offline).
import pathlib
here = pathlib.Path(__file__).resolve().parent
page = (here / "page.html").read_text(encoding="utf-8")
libs = ""
for f in ["pdf.min.js", "pdf.worker.min.js", "jspdf.umd.min.js"]:
    js = (here / "libs" / f).read_text(encoding="utf-8").replace("</script", "<\\/script")
    libs += "<script>\n" + js + "\n</script>\n"
out = here.parent / "app" / "index.html"
out.write_text(page.replace("<!--LIBS-->", libs), encoding="utf-8")
print("wrote", out, out.stat().st_size)
