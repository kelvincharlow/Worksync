
const editors = new WeakMap();

export function initialize(editor, dotNetReference, initialValue, disabled) {
    if (!editor) return;

    editor.innerHTML = initialValue || "";
    editor.contentEditable = (!disabled).toString();

    const handleInput = () => {
        dotNetReference.invokeMethodAsync(
            "OnContentChanged",
            editor.innerHTML
        );
    };

    const handlePaste = (event) => {
        // Paste plain text to avoid importing unsafe external HTML.
        event.preventDefault();

        const text = event.clipboardData?.getData("text/plain") || "";
        document.execCommand("insertText", false, text);
    };

    editor.addEventListener("input", handleInput);
    editor.addEventListener("paste", handlePaste);

    // Preserve editor selection when clicking toolbar buttons.
    const container = editor.closest(".rich-text-editor");
    const toolbar = container?.querySelector(".rich-text-toolbar");

    const handleToolbarMouseDown = (event) => {
        if (event.target.closest("button")) {
            event.preventDefault();
        }
    };

    toolbar?.addEventListener("mousedown", handleToolbarMouseDown);

    editors.set(editor, {
        handleInput,
        handlePaste,
        toolbar,
        handleToolbarMouseDown
    });
}

export function executeCommand(editor, command) {
    if (!editor || editor.contentEditable !== "true") return;

    editor.focus();

    if (command === "createLink") {
        const url = window.prompt("Enter the link URL:");
        if (!url) return;

        try {
            const parsedUrl = new URL(url);

            if (!["http:", "https:", "mailto:"].includes(parsedUrl.protocol)) {
                window.alert("Please enter a valid HTTP, HTTPS or email link.");
                return;
            }

            document.execCommand("createLink", false, parsedUrl.href);
        } catch {
            window.alert("Please enter a valid link URL.");
            return;
        }
    } else {
        document.execCommand(command, false, null);
    }

    editor.dispatchEvent(new Event("input", { bubbles: true }));
}

function getSelectedListItem(editor) {
    const selection = window.getSelection();
    if (!selection || selection.rangeCount === 0) return null;

    let node = selection.anchorNode;
    if (!node || !editor.contains(node)) return null;
    if (node.nodeType === Node.TEXT_NODE) node = node.parentElement;

    return node?.closest("li") || null;
}

function getSelectedList(editor) {
    const item = getSelectedListItem(editor);
    return item?.parentElement || null;
}

export function applyList(editor, listType) {
    if (!editor || editor.contentEditable !== "true") return;

    const orderedTypes = [
        "decimal",
        "lower-alpha",
        "upper-alpha",
        "lower-roman",
        "upper-roman"
    ];

    if (listType === "indent" || listType === "outdent") {
        editor.focus();
        document.execCommand(listType, false, null);
        editor.dispatchEvent(new Event("input", { bubbles: true }));
        return;
    }

    if (listType === "bullet" || listType === "checklist") {
        document.execCommand("insertUnorderedList", false, null);
    } else if (orderedTypes.includes(listType)) {
        document.execCommand("insertOrderedList", false, null);
    } else {
        return;
    }

    const list = getSelectedList(editor);

    if (list && listType === "checklist") {
        list.style.listStyleType = "none";
        list.dataset.listType = "checklist";

        list.querySelectorAll(":scope > li").forEach((item) => {
            if (item.dataset.checklistItem !== "true") {
                item.insertBefore(document.createTextNode("☐ "), item.firstChild);
                item.dataset.checklistItem = "true";
            }
        });
    } else if (list && listType === "bullet") {
        list.style.listStyleType = "disc";
        delete list.dataset.listType;
    } else if (list && orderedTypes.includes(listType)) {
        list.style.listStyleType = listType;
        delete list.dataset.listType;
    }

    editor.focus();
    editor.dispatchEvent(new Event("input", { bubbles: true }));
}

export function formatBlock(editor, heading) {
    if (!editor || editor.contentEditable !== "true") return;

    const allowedBlocks = ["p", "h2", "h3", "h4"];
    if (!allowedBlocks.includes(heading)) return;

    editor.focus();
    document.execCommand("formatBlock", false, heading);
    editor.dispatchEvent(new Event("input", { bubbles: true }));
}

export function setContent(editor, html) {
    if (!editor) return;
    editor.innerHTML = html || "";
}

export function setDisabled(editor, disabled) {
    if (!editor) return;
    editor.contentEditable = (!disabled).toString();
}

export function dispose(editor) {
    if (!editor) return;

    const handlers = editors.get(editor);
    if (!handlers) return;

    editor.removeEventListener("input", handlers.handleInput);
    editor.removeEventListener("paste", handlers.handlePaste);

    handlers.toolbar?.removeEventListener(
        "mousedown",
        handlers.handleToolbarMouseDown
    );

    editors.delete(editor);
}
