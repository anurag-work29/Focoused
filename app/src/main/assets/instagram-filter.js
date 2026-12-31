function installFocusFilter(options, active = true) {
    const installed = Symbol.for("com.focoused.app.filter");
    if (window !== window.top || !options.hosts.includes(location.hostname) || document[installed]) return;

    const homePath = new RegExp(options.homePath);
    const reelsPath = new RegExp(options.reelsPath, "i");
    const authenticationPath = new RegExp(options.authenticationPath);
    const navSelector = 'nav,[role="navigation"],[role="tablist"]';
    const controlSelector = 'a[href],button,[role="button"],[role="tab"]';
    const slotBoundary = navSelector + "," + controlSelector;
    const hiddenControls = new Map();
    const hiddenItems = new Map();
    const dirtyRoots = new Set();
    const dirtyControls = new Set();
    let hostActive = active;
    let observing = false;
    let frame = null;
    let rescan = false;
    let scannedPath = location.pathname;

    function blockedDestination(value) {
        try {
            const url = new URL(value, location.href);
            if (url.protocol !== "https:" || url.port || url.username || url.password ||
                !options.hosts.includes(url.hostname)) return null;
            const path = decodeURIComponent(url.pathname);
            if (homePath.test(path)) return { url, path, section: "home" };
            if (reelsPath.test(path)) return { url, path, section: "reels" };
        } catch {
            // Leave malformed URLs to the browser and native navigation policy.
        }
        return null;
    }

    function shouldHide(control) {
        const target = control.getAttribute("href");
        const destination = target === null ? null : blockedDestination(target);
        if (target !== null && !destination) return false;

        const nav = control.closest(navSelector);
        if (target === null && !nav) return false;
        const icon = control.querySelector("svg");
        const label = (control.getAttribute("aria-label") ?? icon?.getAttribute("aria-label"))?.trim().toLowerCase();
        if (target === null) return label === "home" || label === "reels";

        const { section, path } = destination;
        if (label === "instagram" || control.textContent.trim().toLowerCase() === "instagram") return false;
        if (!nav && control.closest('article,[role="dialog"]')) return false;
        if (label === section) return true;
        // Only remove section tabs. A link to a particular Reel can remain as a preview.
        const isIndex = section === "home" || /^\/+(?:reels?|[^/]+\/reels)\/*$/i.test(path);
        const iconWidth = Number.parseFloat(icon?.getAttribute("width"));
        return isIndex && (nav || (icon && iconWidth > 0 && iconWidth <= 32));
    }

    function navItem(control) {
        // Remove the layout slot when it contains only this control.
        let item = control;
        for (let depth = 0; depth < 4; depth++) {
            const parent = item.parentElement;
            if (!parent || parent.matches(slotBoundary) || parent.children.length !== 1 ||
                parent.textContent.trim() !== item.textContent.trim()) break;
            item = parent;
            if (parent.matches('li,[role="listitem"]')) break;
        }
        return item;
    }

    function reconcile(control) {
        const previous = hiddenControls.get(control);
        const next = control.isConnected && control.matches(controlSelector) && shouldHide(control)
            ? navItem(control) : undefined;
        if (previous === next) return;

        if (previous) {
            hiddenControls.delete(control);
            const state = hiddenItems.get(previous);
            if (--state.count === 0) {
                if (state.display) previous.style.setProperty("display", state.display, state.priority);
                else previous.style.removeProperty("display");
                hiddenItems.delete(previous);
            }
        }
        if (!next) return;

        hiddenControls.set(control, next);
        const state = hiddenItems.get(next);
        if (state) {
            state.count++;
        } else {
            hiddenItems.set(next, {
                count: 1,
                display: next.style.getPropertyValue("display"),
                priority: next.style.getPropertyPriority("display")
            });
            next.style.setProperty("display", "none", "important");
        }
    }

    function drain() {
        frame = null;
        // Previously hidden controls can be removed, reused, or moved to a different layout slot.
        const candidates = new Set(hiddenControls.keys());
        if (rescan) {
            document.querySelectorAll(controlSelector).forEach((control) => candidates.add(control));
            scannedPath = location.pathname;
        } else {
            for (const control of dirtyControls) candidates.add(control);
            for (const root of dirtyRoots) {
                if (!root.isConnected) continue;
                let parent = root.parentElement;
                while (parent && !dirtyRoots.has(parent)) parent = parent.parentElement;
                if (parent) continue;
                if (root.matches(controlSelector)) candidates.add(root);
                root.querySelectorAll(controlSelector).forEach((control) => candidates.add(control));
            }
        }
        dirtyRoots.clear();
        dirtyControls.clear();
        rescan = false;
        candidates.forEach(reconcile);
    }

    function schedule() {
        if (observing && frame === null) frame = requestAnimationFrame(drain);
    }

    const observer = new MutationObserver((records) => {
        for (const record of records) {
            const control = record.target.closest(controlSelector);
            if (control) dirtyControls.add(control);
            if (record.type === "childList") {
                for (const node of record.addedNodes) {
                    if (node instanceof Element) dirtyRoots.add(node);
                }
            } else if (record.attributeName === "role") {
                // Changing a navigation landmark can affect its existing descendants.
                dirtyRoots.add(record.target);
            }
        }
        if (dirtyRoots.size || dirtyControls.size || hiddenControls.size) schedule();
    });

    function syncObservation() {
        const active = hostActive && !document.hidden;
        if (active === observing) return;
        observing = active;
        if (active) {
            observer.observe(document.documentElement, {
                subtree: true,
                childList: true,
                attributes: true,
                attributeFilter: ["href", "aria-label", "role", "width"]
            });
            // Mutations while disconnected are not queued by the browser.
            rescan = true;
            drain();
        } else {
            observer.disconnect();
            if (frame !== null) cancelAnimationFrame(frame);
            frame = null;
            dirtyRoots.clear();
            dirtyControls.clear();
        }
    }

    document[installed] = (active) => {
        hostActive = active;
        syncObservation();
    };
    document.addEventListener("visibilitychange", syncObservation);

    function onRouteChange() {
        // Relative links can resolve differently after an in-page navigation.
        if (location.pathname !== scannedPath) {
            rescan = true;
            schedule();
        }
    }

    document.addEventListener("click", (event) => {
        const link = event.target instanceof Element && event.target.closest("a[href]");
        const destination = link ? blockedDestination(link.href) : null;
        if (!destination) return;
        event.preventDefault();
        event.stopImmediatePropagation();
        location.assign(destination.url.href);
    }, true);

    for (const name of ["pushState", "replaceState"]) {
        const original = history[name];
        history[name] = function (state, unused, url) {
            const destination = url != null ? blockedDestination(url) : null;
            if (destination) {
                if (destination.section === "home" && authenticationPath.test(location.pathname)) {
                    location.replace(options.inbox);
                } else {
                    location.assign(destination.url.href);
                }
                return;
            }
            const result = original.apply(this, arguments);
            onRouteChange();
            return result;
        };
    }
    window.addEventListener("popstate", onRouteChange);
    syncObservation();
}
