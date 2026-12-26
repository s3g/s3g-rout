"use strict";

const byId = id => document.getElementById(id);
const pair = byId("pair");
const code = byId("code");
const library = byId("library");
const selection = byId("selection");
const sampleSelection = byId("sample-selection");
const sampleFolder = byId("sample-folder");
const fileInputs = [selection, sampleSelection, sampleFolder];
byId("folder-choice").hidden = !("webkitdirectory" in sampleFolder);
const send = byId("send");
const progress = byId("progress");
const storageKey = "rout-transfer-token";
let token = "";
let queue = [];
let linked = false;
let sending = false;

try { token = sessionStorage.getItem(storageKey) || ""; } catch (_) {}
const message = text => { byId("status").textContent = text; };

function paired(value) {
  token = value;
  try {
    if (value) sessionStorage.setItem(storageKey, value);
    else sessionStorage.removeItem(storageKey);
  } catch (_) {}
  pair.hidden = Boolean(token);
  library.hidden = !token;
  if (!token) code.focus();
}

function check(status, body) {
  if (status === 401) paired("");
  if (status < 200 || status >= 300) throw new Error(body || "Transfer failed. Try again.");
  return body;
}

async function request(path, method = "GET", headers = {}) {
  if (token) headers["X-ROUT-Token"] = token;
  const response = await fetch(path, { method, headers, cache: "no-store" });
  return check(response.status, await response.text());
}

function sizeLabel(bytes) {
  if (bytes < 0) return "";
  if (bytes < 1024) return bytes + " B";
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + " KiB";
  if (bytes < 1024 * 1024 * 1024) return (bytes / (1024 * 1024)).toFixed(1) + " MiB";
  return (bytes / (1024 * 1024 * 1024)).toFixed(1) + " GiB";
}

async function download(id, name) {
  try {
    const path = await request("/download", "POST", { "X-ROUT-File": id });
    const link = document.createElement("a");
    link.href = path;
    link.download = name.split("/").pop();
    document.body.append(link);
    link.click();
    link.remove();
  } catch (error) { message(error.message); }
}

async function loadSample(file, button) {
  button.disabled = true;
  try {
    message("Loading " + file.name + "…");
    const loaded = await request("/load-sample", "POST", { "X-ROUT-File": file.id });
    message("Loaded " + loaded);
  } catch (error) { message(error.message); }
  finally { button.disabled = false; }
}

function displayList(list, files, emptyMessage) {
  list.replaceChildren();
  if (!files.length) {
    const row = document.createElement("li");
    row.className = "empty";
    row.textContent = emptyMessage;
    list.append(row);
    return;
  }
  for (const file of files) {
    const row = document.createElement("li");
    const title = document.createElement("span");
    title.textContent = file.name;
    const info = document.createElement("small");
    info.textContent = [sizeLabel(file.bytes), file.group === "T" ? "On device" : ""].filter(Boolean).join(" · ");
    title.append(info);
    const button = document.createElement("button");
    button.type = "button";
    button.textContent = "Download";
    button.setAttribute("aria-label", "Download " + file.name);
    button.addEventListener("click", () => download(file.id, file.name));
    const actions = document.createElement("div");
    actions.className = "actions";
    if (file.group === "S") {
      const load = document.createElement("button");
      load.type = "button";
      load.textContent = "Load";
      load.setAttribute("aria-label", "Load " + file.name + " in the active Sample bank");
      load.addEventListener("click", () => loadSample(file, load));
      actions.append(load);
    }
    actions.append(button);
    row.append(title, actions);
    list.append(row);
  }
}

function updateSend() {
  for (const input of fileInputs) input.disabled = sending || !linked;
  send.disabled = sending || !linked || !queue.length;
}

async function refresh() {
  const [writable, ...rows] = (await request("/files")).split("\n");
  linked = writable === "1";
  byId("folder").textContent = linked
    ? "Sample uploads go to the Samples folder. Folder uploads keep their WAV subfolders."
    : "Choose a ROUT folder on the Thor to receive files.";
  const files = rows.map(row => {
    const [id, bytes] = row.split("\t");
    return { id, bytes: Number(bytes), group: id[0], name: decodeURIComponent(id.slice(2)) };
  });
  displayList(byId("projects"), files.filter(file => file.group === "P"), "No projects or scene packs");
  displayList(byId("takes"), files.filter(file => file.group === "R" || file.group === "T"), "No finished recordings");
  displayList(byId("samples"), files.filter(file => file.group === "S"), "No shared samples");
  updateSend();
}

pair.addEventListener("submit", async event => {
  event.preventDefault();
  const button = pair.querySelector("button");
  button.disabled = true;
  try {
    paired(await request("/pair", "POST", { "X-ROUT-Code": code.value }));
    code.value = "";
    message("");
    await refresh();
  } catch (error) { message(error.message); }
  finally { button.disabled = false; }
});

byId("refresh").addEventListener("click", async () => {
  try { await refresh(); message(""); }
  catch (error) { message(error.message); }
});

for (const input of fileInputs) {
  input.addEventListener("change", () => {
    for (const other of fileInputs) if (other !== input) other.value = "";
    const samples = input !== selection;
    const files = Array.from(input.files);
    queue = files.filter(file => !samples || /\.wav$/i.test(file.name)).map(file => ({
      file,
      path: samples ? file.webkitRelativePath || file.name : "",
      id: Array.from(crypto.getRandomValues(new Uint8Array(16)), n => n.toString(16).padStart(2, "0")).join("")
    }));
    message(samples && files.length && !queue.length ? "Choose a folder with WAV files." : "");
    updateSend();
  });
}

function upload(item) {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    xhr.open("POST", "/upload");
    xhr.setRequestHeader("X-ROUT-Token", token);
    if (item.path) xhr.setRequestHeader("X-ROUT-Sample-Path", encodeURIComponent(item.path));
    else xhr.setRequestHeader("X-ROUT-Name", encodeURIComponent(item.file.name));
    xhr.setRequestHeader("X-ROUT-Upload", item.id);
    xhr.upload.onprogress = event => { if (event.lengthComputable) progress.value = event.loaded / event.total; };
    xhr.onload = () => {
      try { resolve(check(xhr.status, xhr.responseText)); }
      catch (error) { reject(error); }
    };
    xhr.onerror = () => reject(new Error("Connection lost. Keep ROUT open and try Send again."));
    xhr.send(item.file);
  });
}

byId("upload").addEventListener("submit", async event => {
  event.preventDefault();
  if (sending || !linked || !queue.length) return;
  sending = true;
  updateSend();
  const count = queue.length;
  let saved = "";
  progress.hidden = false;
  try {
    while (queue.length) {
      const next = queue[0];
      progress.value = 0;
      message("Sending " + (next.path || next.file.name) + " (" + (count - queue.length + 1) + " of " + count + ")");
      saved = await upload(next);
      queue.shift();
    }
    for (const input of fileInputs) input.value = "";
    await refresh();
    message(count === 1 ? "Received by ROUT · " + saved : "Received by ROUT · " + count + " files");
  } catch (error) {
    message((queue.length ? queue[0].file.name + " · " : "") + error.message);
  } finally {
    sending = false;
    progress.hidden = true;
    updateSend();
  }
});

paired(token);
if (token) refresh().catch(error => message(error.message));
