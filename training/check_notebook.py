"""Execute the portable notebook's Python cells locally or in CI, without a Jupyter server."""
from pathlib import Path
import json
import sys

def main():
    if not Path("training/deepnote/Neuro_Training.ipynb").is_file():
        raise SystemExit("Run from repository root")
    notebook=json.loads(Path("training/deepnote/Neuro_Training.ipynb").read_text())
    compiled=[]
    for i,cell in enumerate(notebook["cells"]):
        if cell["cell_type"]=="code":
            source="".join(cell["source"])
            compiled.append(compile(source,f"Neuro_Training.ipynb:cell {i}","exec"))
    if "--compile-only" not in sys.argv:
        namespace={"__name__":"__main__"}
        for code in compiled:
            exec(code,namespace)
    print(f"Verified {len(compiled)} Python notebook cells")

if __name__=="__main__":
    main()
