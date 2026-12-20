#!/usr/bin/env python3
"""Turns a Markdown page into a Word file that also opens in LibreOffice. Usage: word.py page.md out.docx
Needs pandoc and python-docx."""
import os, re, subprocess, sys, tempfile
from docx import Document
from docx.shared import Pt, RGBColor, Cm
from docx.oxml.ns import qn
from docx.oxml import OxmlElement
raw=os.path.join(tempfile.mkdtemp(),'raw.docx')
text=open(sys.argv[1],encoding='utf-8').read()
title=re.search(r'^# (.+)$',text,re.M).group(1)
# Links to other pages of the repository only work in Word as full addresses.
web='https://github.com/22688989/SkyrimSE-DualScreen/blob/modjack/'
text=re.sub(r'\]\((?:\.\./)+([^)]+)\)',lambda m:']('+web+m.group(1)+')',text)
text=re.sub(r'\]\((?!https?:|#)([\w./-]+\.md)\)',lambda m:']('+web+(m.group(1) if '/' in m.group(1) else 'docs/'+m.group(1))+')',text)
subprocess.run(['pandoc','-f','gfm','-o',raw],input=text.encode(),check=True)
d=Document(raw)
for s in d.sections:
    s.page_width,s.page_height=Cm(21),Cm(29.7); s.left_margin=s.right_margin=Cm(2); s.top_margin=s.bottom_margin=Cm(2)
def font(st,size,bold=None,color=None,before=None,after=None,name='Arial'):
    st.font.name=name; st.font.size=Pt(size)
    rf=st.element.get_or_add_rPr().get_or_add_rFonts()
    for k in list(rf.attrib): del rf.attrib[k]
    for k in ('ascii','hAnsi','cs','eastAsia'): rf.set(qn('w:'+k),name)
    if bold is not None: st.font.bold=bold
    if color: st.font.color.rgb=RGBColor.from_string(color)
    if before is not None: st.paragraph_format.space_before=Pt(before); st.paragraph_format.space_after=Pt(after)
N=d.styles
by={x.name:x for x in N}
for n in ('Normal','Body Text','First Paragraph','Compact'):
    if n in [x.name for x in N]: font(by[n],11,before=6 if n!='Compact' else 2,after=6 if n!='Compact' else 2)
for n,z,b,a in (('Heading 1',20,0,8),('Heading 2',15,16,6),('Heading 3',12,12,4)):
    font(by[n],z,True,'1F2937',b,a); by[n].font.italic=False; by[n].paragraph_format.keep_with_next=True
for st in N:
    if st.name in ('Verbatim Char','Source Code'): font(st,10,name='Courier New')
W=Cm(17)
for t in d.tables:
    n=len(t.columns)
    w={2:[.4,.6],3:[.28,.36,.36],4:[.22,.26,.26,.26]}.get(n,[1/n]*n)
    if t.cell(0,0).text in ('Test on an AYN Thor Max',): w=[.55,.45]
    if t.cell(0,0).text=='#': w=[.06]+[.94/(n-1)]*(n-1)
    if t.cell(0,0).text=='List': w=[.5,.25,.25]
    if t.cell(0,0).text in ('Part','Profile'): w=[.3,.7]
    t.autofit=False; p=t._tbl.tblPr
    for j in p.findall(qn('w:jc')): p.remove(j)
    for tag in ('w:tblW','w:tblLayout','w:tblBorders'):
        for e in p.findall(qn(tag)): p.remove(e)
    e=OxmlElement('w:tblW'); e.set(qn('w:w'),str(int(W.twips))); e.set(qn('w:type'),'dxa'); 
    st=p.find(qn('w:tblStyle')); st.addnext(e) if st is not None else p.insert(0,e)
    jc=p.find(qn('w:jc'))
    b=OxmlElement('w:tblBorders')
    for k in ('top','left','bottom','right','insideH','insideV'):
        x=OxmlElement('w:'+k); x.set(qn('w:val'),'single'); x.set(qn('w:sz'),'4'); x.set(qn('w:space'),'0'); x.set(qn('w:color'),'BFC5CD'); b.append(x)
    (jc if jc is not None else e).addnext(b)
    l=OxmlElement('w:tblLayout'); l.set(qn('w:type'),'fixed'); b.addnext(l)
    for i,g in enumerate(t._tbl.tblGrid.findall(qn('w:gridCol'))): g.set(qn('w:w'),str(int(W.twips*w[i])))
    for r,row in enumerate(t.rows):
        tp=row._tr.get_or_add_trPr(); c=OxmlElement('w:cantSplit'); tp.insert(0,c)
        for i,cell in enumerate(row.cells):
            cell.width=int(W*w[i])
            for q in cell.paragraphs:
                q.paragraph_format.keep_with_next = None
                for run in q.runs:
                    run.font.size=Pt(10 if run.style.name!='Verbatim Char' else 9)
                    if r==0: run.font.bold=True
            if r==0:
                sh=OxmlElement('w:shd'); sh.set(qn('w:val'),'clear'); sh.set(qn('w:color'),'auto'); sh.set(qn('w:fill'),'E8ECF1'); cell._tc.get_or_add_tcPr().append(sh)
for x in d.settings.element.findall(qn('w:zoom')): d.settings.element.remove(x)
for x in list(d.settings.element.findall(qn('w:embedSystemFonts'))): d.settings.element.remove(x)
for x in d.sections: x.gutter=Cm(0); x.header_distance=x.footer_distance=Cm(1.25)
for q in d.element.body.iter(qn('w:pPr')):
    st=q.find(qn('w:pStyle'))
    if st is not None: q.remove(st); q.insert(0,st)
for q in d.element.body.iter(qn('w:tblPr')):
    for j in q.findall(qn('w:jc')): q.remove(j)
for t in d.tables:
    for q in (p for r in t.rows for c in r.cells for p in c.paragraphs): q.paragraph_format.space_before=Pt(2); q.paragraph_format.space_after=Pt(2)
d.core_properties.title=title
d.save(sys.argv[2])
