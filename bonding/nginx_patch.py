"""Insert one include into the known managed panel HTTPS vhost; fail on ambiguity."""
import pathlib,re,sys
def patch(text,domain,snippet):
    if "# Managed by IranPro Panel SSL setup" not in text:raise ValueError("unmanaged Nginx file")
    rx=r"(?m)^(\s*listen\s+443\s+ssl;\s*\n\s*server_name\s+"+re.escape(domain)+r";)[ \t]*$"
    found=list(re.finditer(rx,text))
    if len(found)!=1:raise ValueError("expected exactly one managed HTTPS vhost")
    include="    include "+snippet+";"
    if include in text:
        if text.count(include)!=1 or not text[found[0].end():].startswith("\n"+include):raise ValueError("unexpected existing include")
        return text
    if "/iranpro-bonding/v2" in text:raise ValueError("existing conflicting location")
    i=found[0].end();return text[:i]+"\n"+include+text[i:]
if __name__=="__main__":
    path,domain,snippet=sys.argv[1:]
    print(patch(pathlib.Path(path).read_text(),domain,snippet),end="")
