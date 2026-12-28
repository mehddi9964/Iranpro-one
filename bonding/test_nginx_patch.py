from nginx_patch import patch
source="""# Managed by IranPro Panel SSL setup
server {
    listen 80;
    server_name bot1.iranpro1.site;
    location / {return 301 https://bot1.iranpro1.site$request_uri;}
}
server {
    listen 443 ssl;
    server_name bot1.iranpro1.site;
    ssl_certificate /foo;
    location / {proxy_pass http://127.0.0.1:8000;}
}
"""
path="/etc/nginx/snippets/iranpro-bonding-bot1.iranpro1.site.conf"
line="    include "+path+";\n"
modified=patch(source,"bot1.iranpro1.site",path)
assert modified.replace(line,"")==source
assert patch(modified,"bot1.iranpro1.site",path)==modified
for invalid in [source.replace("# Managed by IranPro Panel SSL setup",""),source+source,source.replace("listen 443 ssl;","listen 444 ssl;")]:
    try:patch(invalid,"bot1.iranpro1.site",path);raise AssertionError("unsafe modification accepted")
    except ValueError:pass
print("PASS managed HTTPS vhost only, idempotent include, exact original recovery, rejects ambiguous/unmanaged")
