import sqlite3, re, time, os, tempfile, statistics
S=[11,84,98,1342,1661]
def body(i):
    t=open(f"sample_data/pg{i}.txt",encoding="utf-8").read().replace("\r\n","\n")
    a=t.index("*** START OF THE PROJECT GUTENBERG EBOOK"); a=t.index("\n",a); b=t.index("*** END OF THE PROJECT GUTENBERG EBOOK")
    toks=re.findall(r"[a-z]+",t[a:b].lower()); d={}
    for p,w in enumerate(toks): d.setdefault(w,[]).append(str(p))
    return {w:",".join(v) for w,v in d.items()}
B={i:body(i) for i in S}
print("N,index,postings,delete_ms_median")
for idx in (False,True):
  for N in (25,50,100,200):
    f=tempfile.mktemp(suffix=".db"); c=sqlite3.connect(f); c.execute("PRAGMA journal_mode=WAL")
    c.execute("CREATE TABLE postings(term TEXT NOT NULL, book_id INTEGER NOT NULL, positions TEXT NOT NULL, PRIMARY KEY(term,book_id)) WITHOUT ROWID")
    if idx: c.execute("CREATE INDEX idx_postings_book ON postings(book_id)")
    for k in range(N):
        s=S[k%5]; bid=s*1000+k//5
        c.executemany("INSERT INTO postings VALUES(?,?,?)",[(w,bid,p) for w,p in B[s].items()]); c.commit()
    n=c.execute("select count(*) from postings").fetchone()[0]
    ts=[]
    for r in range(7):
        t=time.perf_counter(); c.execute("DELETE FROM postings WHERE book_id=?",(11000,)); ts.append((time.perf_counter()-t)*1000); c.rollback()
    print(f"{N},{idx},{n},{statistics.median(ts):.2f}")
    c.close(); os.remove(f)
