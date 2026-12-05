// One browser tab keeps one socket while the user changes hashtags.
(() => {
    const form = document.querySelector("form[data-live-url]");
    if (!form || !window.WebSocket) return;

    const panel = document.getElementById("live-panel");
    const status = document.getElementById("live-status");
    const history = document.getElementById("live-history");
    const feed = document.getElementById("live-posts");
    let socket;
    let pendingTag;
    let count = 0;

    // Mastodon fields enter the DOM as text, including author names and post content.
    function appendText(parent, tag, value, className) {
        const element = document.createElement(tag);
        element.textContent = value;
        if (className) element.className = className;
        parent.append(element);
        return element;
    }

    function postCard(post) {
        const card = document.createElement("article");
        card.className = "post";
        appendText(card, "h2", post.author, "author");
        appendText(card, "p", "@" + post.handle, "handle");
        appendText(card, "p", [post.date, post.language, post.visibility].join(" · "), "handle");
        appendText(card, "p", post.content || "This post has no text content.", "post-content");
        const link = appendText(card, "a", "View original post", "original-link");
        link.href = post.url; // The server mapper validates the absolute HTTP(S) URL.
        link.rel = "nofollow noreferrer";
        return card;
    }

    function receive(message) {
        const event = JSON.parse(message.data);
        if (event.type === "started") {
            document.body.classList.add("live-active");
            document.querySelector("main > h1").textContent = "Live results for #" + event.hashtag;
            feed.replaceChildren();
            count = 0;
            history.textContent = "Search history: " + event.history.map(tag => "#" + tag).join(" · ");
            status.textContent = "Connected. Loading the latest posts…";
        } else if (event.type === "posts") {
            const batch = document.createDocumentFragment();
            for (const post of event.posts) batch.append(postCard(post));
            feed.append(batch);
            count += event.posts.length;
            status.textContent = count ? count + " posts · Listening for updates." :
                    "No posts yet. Listening for updates.";
        } else if (event.type === "problem") {
            status.textContent = event.message + (event.retrying ? " Retrying automatically." : "");
        }
    }

    form.addEventListener("submit", event => {
        event.preventDefault();
        panel.hidden = false;
        pendingTag = form.elements.hashtag.value;
        if (socket?.readyState === WebSocket.OPEN) {
            socket.send(pendingTag);
            return;
        }
        if (socket?.readyState === WebSocket.CONNECTING) return;

        const url = new URL(form.dataset.liveUrl, location.href);
        url.protocol = location.protocol === "https:" ? "wss:" : "ws:";
        status.textContent = "Connecting…";
        const connection = new WebSocket(url);
        socket = connection;
        connection.onopen = () => connection.send(pendingTag);
        connection.onmessage = receive;
        connection.onclose = () => {
            if (socket === connection) status.textContent = "Disconnected. Search again to reconnect.";
        };
    });
})();
