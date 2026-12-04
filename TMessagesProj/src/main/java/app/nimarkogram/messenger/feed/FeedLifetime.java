// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

final class FeedLifetime {
    private final int account;
    private final long user;
    private final int loginTime;
    private long generation;
    private boolean active;
    private boolean closed;

    FeedLifetime(int account, long user, int loginTime) {
        this.account = account;
        this.user = user;
        this.loginTime = loginTime;
    }

    boolean owns(int account, long user, int loginTime) {
        return !closed && this.user != 0 && this.account == account
                && this.user == user && this.loginTime == loginTime;
    }

    void resume() {
        active = !closed;
    }

    void pause() {
        active = false;
        invalidate();
    }

    void close() {
        closed = true;
        pause();
    }

    void invalidate() {
        generation++;
    }

    long ticket() {
        return generation;
    }

    boolean accepts(long ticket, int account, long user, int loginTime) {
        return active && generation == ticket && owns(account, user, loginTime);
    }
}
