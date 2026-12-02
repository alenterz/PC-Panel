import json
import os
import re
import tkinter as tk
from tkinter import filedialog, messagebox, ttk

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
APPS_FILE = os.path.join(SCRIPT_DIR, "apps.json")


def slugify(text):
    s = re.sub(r"[^a-zA-Z0-9]+", "_", text.lower()).strip("_")
    return s[:24] or "app"


def load_apps():
    if not os.path.isfile(APPS_FILE):
        return []
    try:
        with open(APPS_FILE, "r", encoding="utf-8") as f:
            data = json.load(f)
        if isinstance(data, dict):
            data = data.get("apps", [])
        return data if isinstance(data, list) else []
    except Exception:
        return []


def save_apps(apps):
    with open(APPS_FILE, "w", encoding="utf-8") as f:
        json.dump(apps, f, ensure_ascii=False, indent=2)


class AppManagerUI:
    def __init__(self, root):
        self.root = root
        self.root.title("PC Panel - Uygulama ve Oyun Yöneticisi")
        self.root.geometry("760x540")
        self.root.configure(bg="#0B1017")
        self.apps = load_apps()

        style = ttk.Style()
        style.theme_use("clam")
        style.configure("Treeview", background="#111722", foreground="#E6EDF3", fieldbackground="#111722", rowheight=28)
        style.configure("Treeview.Heading", background="#1E2733", foreground="#2DD4BF", font=("Segoe UI", 10, "bold"))

        top = tk.Frame(root, bg="#0B1017", padx=16, pady=12)
        top.pack(fill="x")
        tk.Label(top, text="PC Panel — 2. Sayfa Uygulama Yöneticisi", fg="#E6EDF3", bg="#0B1017", font=("Segoe UI", 14, "bold")).pack(side="left")
        tk.Button(top, text="PC'yi Tara (Başlat Menüsü)", command=self.scan_start_menu, bg="#1E2733", fg="#2DD4BF", relief="flat", padx=12, pady=6).pack(side="right")

        mid = tk.Frame(root, bg="#0B1017", padx=16)
        mid.pack(fill="both", expand=True)

        self.tree = ttk.Treeview(mid, columns=("name", "cat", "path"), show="headings")
        self.tree.heading("name", text="Ad")
        self.tree.heading("cat", text="Kategori")
        self.tree.heading("path", text="Hedef (.exe / .lnk / URL)")
        self.tree.column("name", width=180)
        self.tree.column("cat", width=90, anchor="center")
        self.tree.column("path", width=430)
        self.tree.pack(side="left", fill="both", expand=True)

        sb = ttk.Scrollbar(mid, orient="vertical", command=self.tree.yview)
        self.tree.configure(yscrollcommand=sb.set)
        sb.pack(side="right", fill="y")

        form = tk.Frame(root, bg="#111722", padx=16, pady=12)
        form.pack(fill="x", padx=16, pady=12)

        tk.Label(form, text="Ad:", fg="#94A3B8", bg="#111722").grid(row=0, column=0, sticky="w")
        self.ent_name = tk.Entry(form, width=24, bg="#0B1017", fg="#E6EDF3", insertbackground="#E6EDF3", relief="flat")
        self.ent_name.grid(row=0, column=1, padx=6, pady=4, sticky="w")

        tk.Label(form, text="Kategori:", fg="#94A3B8", bg="#111722").grid(row=0, column=2, sticky="w", padx=(10, 0))
        self.var_cat = tk.StringVar(value="app")
        ttk.Combobox(form, textvariable=self.var_cat, values=["app", "game"], width=10, state="readonly").grid(row=0, column=3, padx=6, pady=4, sticky="w")

        tk.Label(form, text="Yol / URL:", fg="#94A3B8", bg="#111722").grid(row=1, column=0, sticky="w")
        self.ent_path = tk.Entry(form, width=50, bg="#0B1017", fg="#E6EDF3", insertbackground="#E6EDF3", relief="flat")
        self.ent_path.grid(row=1, column=1, columnspan=3, padx=6, pady=4, sticky="we")

        tk.Button(form, text="Gözat (.exe / .lnk)", command=self.browse_file, bg="#1E2733", fg="#E6EDF3", relief="flat", padx=10, pady=4).grid(row=1, column=4, padx=6)

        btns = tk.Frame(root, bg="#0B1017", padx=16)
        btns.pack(fill="x", pady=(0, 14))
        tk.Button(btns, text="+ Ekle ve Kaydet", command=self.add_app, bg="#2DD4BF", fg="#080C12", font=("Segoe UI", 10, "bold"), relief="flat", padx=14, pady=6).pack(side="left")
        tk.Button(btns, text="Seçiliyi Sil", command=self.delete_selected, bg="#EF4444", fg="#FFFFFF", relief="flat", padx=12, pady=6).pack(side="left", padx=10)
        tk.Label(btns, text="Değişiklikler 1 sn içinde tablete yansır.", fg="#7D8A99", bg="#0B1017").pack(side="right")

        self.refresh_tree()

    def refresh_tree(self):
        for item in self.tree.get_children():
            self.tree.delete(item)
        for app in self.apps:
            cat_tr = "Oyun" if app.get("category") == "game" else "Uygulama"
            self.tree.insert("", "end", values=(app.get("name", ""), cat_tr, app.get("path", "")))

    def browse_file(self):
        path = filedialog.askopenfilename(
            title="Uygulama veya Kısayol Seçin",
            filetypes=[("Uygulama / Kısayol", "*.exe;*.lnk;*.url;*.bat"), ("Tüm Dosyalar", "*.*")],
        )
        if path:
            self.ent_path.delete(0, tk.END)
            self.ent_path.insert(0, path)
            if not self.ent_name.get().strip():
                base = os.path.splitext(os.path.basename(path))[0]
                self.ent_name.insert(0, base)

    def add_app(self):
        name = self.ent_name.get().strip()
        path = self.ent_path.get().strip().strip('"')
        cat = self.var_cat.get()
        if not name or not path:
            messagebox.showwarning("Eksik Bilgi", "Lütfen uygulama adını ve yolunu (veya URL) girin.")
            return
        existing_ids = {a.get("id") for a in self.apps}
        app_id = slugify(name)
        idx = 2
        while app_id in existing_ids:
            app_id = f"{slugify(name)[:20]}_{idx}"
            idx += 1
        self.apps.append({"id": app_id, "name": name, "category": cat, "path": path})
        save_apps(self.apps)
        self.ent_name.delete(0, tk.END)
        self.ent_path.delete(0, tk.END)
        self.refresh_tree()

    def delete_selected(self):
        sel = self.tree.selection()
        if not sel:
            return
        idx = self.tree.index(sel[0])
        if 0 <= idx < len(self.apps):
            del self.apps[idx]
            save_apps(self.apps)
            self.refresh_tree()

    def scan_start_menu(self):
        start_dirs = [
            os.path.join(os.environ.get("APPDATA", ""), r"Microsoft\Windows\Start Menu\Programs"),
            os.path.join(os.environ.get("ProgramData", ""), r"Microsoft\Windows\Start Menu\Programs"),
        ]
        existing_paths = {a.get("path", "").lower() for a in self.apps}
        existing_ids = {a.get("id") for a in self.apps}
        skip_words = ("uninstall", "kaldır", "readme", "help", "yardım", "update", "setup")
        added = 0
        for sdir in start_dirs:
            if not sdir or not os.path.isdir(sdir):
                continue
            for root_dir, _, files in os.walk(sdir):
                for fn in files:
                    if not fn.lower().endswith(".lnk"):
                        continue
                    full = os.path.join(root_dir, fn)
                    if full.lower() in existing_paths:
                        continue
                    base = os.path.splitext(fn)[0].strip()
                    if not base or any(w in base.lower() for w in skip_words):
                        continue
                    app_id = slugify(base)
                    i = 2
                    while app_id in existing_ids:
                        app_id = f"{slugify(base)[:20]}_{i}"
                        i += 1
                    existing_ids.add(app_id)
                    existing_paths.add(full.lower())
                    self.apps.append({"id": app_id, "name": base, "category": "app", "path": full})
                    added += 1
                    if added >= 12:
                        break
                if added >= 12:
                    break
            if added >= 12:
                break
        if added > 0:
            save_apps(self.apps)
            self.refresh_tree()
            messagebox.showinfo("Tarama Tamamlandı", f"{added} yeni uygulama eklendi.")
        else:
            messagebox.showinfo("Bilgi", "Eklenecek yeni uygulama bulunamadı.")


if __name__ == "__main__":
    root = tk.Tk()
    AppManagerUI(root)
    root.mainloop()
