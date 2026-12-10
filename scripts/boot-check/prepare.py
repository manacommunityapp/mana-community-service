"""Prepares what the boot check needs from the repository.

Usage: python prepare.py <repository root> <output directory>

Writes:
  application-local.yaml  the production settings, with encrypted values replaced by placeholders
  prepare.sql             the schemas and enum types that Hibernate expects to exist
"""
import glob
import os
import re
import sys

repo, out = sys.argv[1], sys.argv[2]
main = os.path.join(repo, "src", "main")


def read(path):
    with open(path, encoding="utf-8", errors="ignore") as handle:
        return handle.read()


production = read(os.path.join(main, "resources", "application-prod.yaml"))
with open(os.path.join(out, "application-local.yaml"), "w", encoding="utf-8") as handle:
    handle.write(re.sub(r":ENC\([^)]*\)\}", ":unused}", production))

schemas, types = {"manacommunity"}, {}
for path in sorted(glob.glob(os.path.join(main, "resources", "db", "migration", "*.sql"))):
    sql = read(path)
    for match in re.finditer(r"CREATE\s+SCHEMA\s+(?:IF\s+NOT\s+EXISTS\s+)?\"?([a-z_][a-z0-9_]*)", sql, re.I):
        schemas.add(match.group(1).lower())
    enum = r"CREATE\s+TYPE\s+(?:IF\s+NOT\s+EXISTS\s+)?([\w.\"]+)\s+AS\s+ENUM\s*\((.*?)\)\s*;"
    for match in re.finditer(enum, sql, re.S | re.I):
        types.setdefault(match.group(1).split(".")[-1].strip('"').lower(), match.group(2))

for path in glob.glob(os.path.join(main, "java", "**", "*.java"), recursive=True):
    schemas.update(re.findall(r"@Table\([^)]*schema\s*=\s*\"([a-z_0-9]+)\"", read(path)))

with open(os.path.join(out, "prepare.sql"), "w", encoding="utf-8") as handle:
    for name in sorted(schemas):
        handle.write(f"CREATE SCHEMA IF NOT EXISTS {name};\n")
    for name, values in sorted(types.items()):
        handle.write(f"CREATE TYPE public.{name} AS ENUM ({values});\n")
