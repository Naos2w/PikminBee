const MAX_SELECTION = 100;
const MAX_BACKUP_BYTES = 8 * 1024 * 1024;
const API = "/api/saved/library/";
const blockers = {
  DUPLICATE_EXISTING_ID: "目前收藏有重複識別碼。",
  DUPLICATE_BACKUP_ID: "備份有重複識別碼。",
  INVALID_PLACE: "備份包含無效的地點。",
  INVALID_ROUTE: "備份包含無效的路線。",
  LEGACY_ROUTE_REVIEW: "備份含有舊版路線，需先確認相容性。",
  ID_CONFLICT: "同識別碼的收藏內容不同，請確認備份來源。",
  ROUTE_CAPACITY: "匯入後會超過路線收藏上限。",
  PLACE_CAPACITY: "匯入後會超過地點收藏上限。",
};
const wait = milliseconds => new Promise(resolve => setTimeout(resolve, milliseconds));

export function installSavedLibrary({request, visibleItems, refresh, note}) {
  const at = id => document.getElementById("saved-" + id);
  const batchDialog = at("batch-dialog");
  const batchList = at("batch-list");
  const categoryInput = at("batch-name");
  const backupDialog = at("backup-dialog");
  const backupFile = at("backup-file");
  const backupDetails = at("backup-details");
  const backupApply = at("backup-apply");
  let library, selected = new Set(), batchPhase = "select", batchBusy = false;
  let transfer = null, backupGeneration = 0, backupPhase = "", backupBusy = false;

  function showBatchPhase(phase) {
    batchPhase = phase;
    const choosing = phase === "select";
    const settingCategory = phase === "category";
    at("batch-title").textContent = choosing ? "選取收藏" : settingCategory ? "設定分類" : "確認刪除收藏";
    for (const id of ["batch-list", "batch-category", "batch-delete"])
      at(id).classList.toggle("hidden", !choosing);
    for (const id of ["batch-label", "batch-name", "batch-clear"])
      at(id).classList.toggle("hidden", !settingCategory);
    for (const id of ["batch-back", "batch-apply"])
      at(id).classList.toggle("hidden", choosing);
    at("batch-apply").textContent = settingCategory ? "儲存" : "確認刪除";
    at("batch-apply").disabled = settingCategory;
    at("batch-status").textContent = choosing ? "已選取 " + selected.size + " 筆"
      : settingCategory ? "將設定 " + selected.size + " 筆收藏"
      : "將從收藏清單移除 " + selected.size + " 筆。";
    if (settingCategory) {
      categoryInput.value = "";
      categoryInput.focus();
    }
  }

  function syncSelection() {
    for (const checkbox of batchList.querySelectorAll("input")) {
      checkbox.disabled = !checkbox.checked && selected.size >= MAX_SELECTION;
    }
    at("batch-status").textContent = "已選取 " + selected.size + " 筆" +
      (selected.size >= MAX_SELECTION ? "，已達單次上限" : "");
    at("batch-category").disabled = selected.size === 0;
    at("batch-delete").disabled = selected.size === 0;
  }

  at("manage").addEventListener("click", () => {
    const visible = visibleItems();
    if (!visible.items.length) return;
    library = visible.library;
    selected.clear();
    batchList.replaceChildren();
    for (const item of visible.items) {
      const row = document.createElement("label");
      row.className = "saved-batch-item";
      const checkbox = document.createElement("input");
      checkbox.type = "checkbox";
      const title = document.createElement("span");
      title.textContent = item.name + (item.category ? " · " + item.category : "");
      checkbox.addEventListener("change", () => {
        const id = String(item.id);
        if (checkbox.checked) selected.add(id);
        else selected.delete(id);
        syncSelection();
      });
      row.append(checkbox, title);
      batchList.append(row);
    }
    showBatchPhase("select");
    syncSelection();
    batchDialog.showModal();
  });
  at("batch-category").addEventListener("click", () => showBatchPhase("category"));
  at("batch-delete").addEventListener("click", () => showBatchPhase("delete"));
  at("batch-back").addEventListener("click", () => showBatchPhase("select"));
  at("batch-close").addEventListener("click", () => { if (!batchBusy) batchDialog.close(); });
  batchDialog.addEventListener("cancel", event => { if (batchBusy) event.preventDefault(); });
  batchDialog.addEventListener("close", () => { batchList.replaceChildren(); selected.clear(); });
  categoryInput.addEventListener("input", () => {
    at("batch-apply").disabled = !categoryInput.value.trim() || /[\x00-\x1f\x7f-\x9f]/.test(categoryInput.value);
  });
  at("batch-clear").addEventListener("click", () => void commitBatch("category", null));
  at("batch-apply").addEventListener("click", () => {
    if (batchPhase === "category") void commitBatch("category", categoryInput.value.trim());
    else if (batchPhase === "delete") void commitBatch("delete");
  });

  async function commitBatch(action, category) {
    if (batchBusy || !selected.size) return;
    batchBusy = true;
    const ids = [...selected];
    const body = action === "delete"
      ? {library, action, ids, confirmedCount: ids.length}
      : {library, action, ids, category};
    for (const id of ["batch-apply", "batch-clear", "batch-back", "batch-close"]) at(id).disabled = true;
    try {
      await request(API + "batch", "POST", body);
      batchDialog.close();
      await refresh();
      note(action === "delete" ? "已移除 " + ids.length + " 筆收藏" : "已更新 " + ids.length + " 筆收藏的分類");
    } catch (error) {
      at("batch-status").textContent = error.message;
    } finally {
      batchBusy = false;
      for (const id of ["batch-apply", "batch-clear", "batch-back", "batch-close"]) at(id).disabled = false;
    }
  }

  function showBackup(phase, title, detail, action) {
    backupPhase = phase;
    at("backup-title").textContent = title;
    backupDetails.textContent = detail;
    backupApply.textContent = action || "確認";
    backupApply.disabled = !action;
    backupApply.classList.toggle("hidden", !action);
    if (!backupDialog.open) backupDialog.showModal();
  }

  function discardBackup() {
    backupGeneration++;
    backupBusy = false;
    const id = transfer;
    transfer = null;
    if (id) void request(API + "cancel", "POST", {id}).catch(() => {});
  }

  at("backup-close").addEventListener("click", () => backupDialog.close());
  backupDialog.addEventListener("close", discardBackup);
  at("backup-export").addEventListener("click", () => {
    showBackup("export", "匯出收藏備份", "備份包含地點、路線、分類及座標。檔案未加密，請選擇你信任的儲存位置。", "下載備份");
  });
  at("backup-import").addEventListener("click", () => backupFile.click());
  backupFile.addEventListener("change", () => {
    const file = backupFile.files[0];
    backupFile.value = "";
    if (file) void prepareBackup(file);
  });

  async function sendChunk(body, stillOpen) {
    for (let retry = 0; retry < 12 && stillOpen(); retry++) {
      try {
        return await request(API + "chunk", "POST", body);
      } catch (error) {
        if (error.status !== 429) throw error;
        await wait(1000);
      }
    }
    if (stillOpen()) throw Error("手機目前忙碌，請重新選擇備份");
  }

  async function prepareBackup(file) {
    if (file.size < 48 || file.size > MAX_BACKUP_BYTES) {
      showBackup("error", "無法讀取收藏備份", "檔案格式或大小不符，最多支援 8 MB。");
      return;
    }
    const generation = ++backupGeneration;
    const stillOpen = () => generation === backupGeneration && backupDialog.open;
    showBackup("loading", "正在讀取收藏備份", "準備檔案…");
    try {
      const data = new Uint8Array(await file.arrayBuffer());
      if (!stillOpen()) return;
      const {id, chunkBytes} = await request(API + "begin", "POST", {bytes: data.length});
      if (!stillOpen()) {
        void request(API + "cancel", "POST", {id}).catch(() => {});
        return;
      }
      transfer = id;
      if (!Number.isInteger(chunkBytes) || chunkBytes < 1 || chunkBytes > 4096) throw Error("備份傳輸格式無效");
      for (let offset = 0; offset < data.length && stillOpen(); offset += chunkBytes) {
        const chunk = data.subarray(offset, offset + chunkBytes);
        await sendChunk({id, offset, data: btoa(String.fromCharCode(...chunk))}, stillOpen);
        if (!stillOpen()) return;
        backupDetails.textContent = "正在傳送備份 " + Math.floor((offset + chunk.length) * 100 / data.length) + "%";
        if (offset + chunk.length < data.length) await wait(270);
      }
      if (!stillOpen()) return;
      const preview = await request(API + "preview", "POST", {id});
      if (!stillOpen()) return;
      const counts = (label, values) =>
        label + "  新增 " + values.new + "、相同 " + values.identical + "、衝突 " + values.conflicting;
      const details = [counts("地點", preview.places), counts("路線", preview.routes),
        ...(preview.blockers || []).map(code => blockers[code] || "備份需要檢查。")];
      if (preview.canApply) details.push("相同的收藏會保留原樣。");
      else if (!preview.blockers?.length) details.push("這份備份沒有需要新增的收藏。");
      showBackup("import", "收藏匯入預覽", details.join("\n"), preview.canApply ? "新增收藏" : null);
    } catch (error) {
      if (stillOpen()) showBackup("error", "無法讀取收藏備份", error.message);
    }
  }

  backupApply.addEventListener("click", async () => {
    if (backupBusy) return;
    backupBusy = true;
    backupApply.disabled = true;
    const generation = backupGeneration;
    const phase = backupPhase;
    try {
      if (phase === "export") {
        const blob = await request(API + "backup", "GET", null, true, true);
        if (generation !== backupGeneration || !backupDialog.open) return;
        const url = URL.createObjectURL(blob);
        const file = document.createElement("a");
        file.href = url;
        file.download = "PikminBee-收藏備份.pikminbee";
        file.click();
        setTimeout(() => URL.revokeObjectURL(url), 30_000);
        backupDialog.close();
        note("已下載收藏備份");
      } else if (phase === "import" && transfer) {
        const id = transfer;
        transfer = null;
        await request(API + "confirm", "POST", {id});
        if (generation !== backupGeneration || !backupDialog.open) return;
        backupDialog.close();
        await refresh();
        note("已匯入收藏");
      }
    } catch (error) {
      if (generation === backupGeneration && backupDialog.open) showBackup("error", "收藏備份操作失敗", error.message);
    } finally {
      backupBusy = false;
    }
  });

  return () => {
    if (batchDialog.open) batchDialog.close();
    if (backupDialog.open) backupDialog.close();
    discardBackup();
  };
}
