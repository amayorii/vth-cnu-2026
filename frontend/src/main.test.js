import { describe, it, expect, beforeEach, vi } from 'vitest';

vi.hoisted(() => {
    const store = new Map();
    const mock = {
        getItem: (key) => (store.has(key) ? store.get(key) : null),
        setItem: (key, val) => store.set(key, String(val)),
        removeItem: (key) => store.delete(key),
        clear: () => store.clear()
    };
    Object.defineProperty(globalThis, 'localStorage', {
        value: mock,
        configurable: true,
        writable: true
    });
});

import { renderRosterUI, isValidMatchResult, resolveHalUrl, loadRoster, transferCaptain } from './main.js';

describe('HATEOAS UI Contract Tests (ua.cdu.edu.fotius.fspm.valorant)', () => {
    beforeEach(() => {
        document.body.innerHTML = `
            <div id="auth-box"></div>
            <div id="user-select"></div>
            <div id="roster-header"></div>
            <div id="agents-grid"></div>
            <div id="hateoas-actions"></div>
        `;
    });

    it('GIVEN Roster response WITH _links.lock_in THEN renders Lock In button in DOM', () => {
        const mockRoster = {
            id: "r-101", mapName: "Ascent", status: "DRAFT", members: [],
            _links: { lock_in: { href: "/api/v1/rosters/r-101/lock", method: "POST" } }
        };
        renderRosterUI(mockRoster);
        const lockBtn = document.getElementById('lock-btn');
        expect(lockBtn).not.toBeNull();
        expect(lockBtn.textContent).toBe('LOCK IN ROSTER');
    });

    it("GIVEN null roster with reason 'unauthenticated' THEN shows Not Logged In prompt and pulses auth-box", () => {
        renderRosterUI(null, 'unauthenticated');
        const header = document.getElementById('roster-header');
        expect(header.textContent).toMatch(/Not Logged In/i);
        const gotoBtn = document.getElementById('goto-login-btn');
        expect(gotoBtn).not.toBeNull();
        expect(document.getElementById('auth-box').className).toMatch(/animate-pulse/);
    });

    it("GIVEN null roster with reason 'error' THEN clears any pulse and shows no login prompt", () => {
        renderRosterUI(null, 'error');
        const header = document.getElementById('roster-header');
        expect(header.innerHTML).toBe('');
        expect(document.getElementById('auth-box').className).not.toMatch(/animate-pulse/);
    });

    it('GIVEN authenticated roster THEN clears auth-box pulse left over from a prior prompt', () => {
        renderRosterUI(null, 'unauthenticated');
        expect(document.getElementById('auth-box').className).toMatch(/animate-pulse/);
        const mockRoster = {
            id: "r-101", mapName: "Ascent", status: "DRAFT", members: [],
            _links: {}
        };
        renderRosterUI(mockRoster);
        expect(document.getElementById('auth-box').className).not.toMatch(/animate-pulse/);
    });

    it('GIVEN ARCHIVED roster THEN renders UNARCHIVE ROSTER button', () => {
        const mockRoster = {
            id: "r-101", mapName: "Ascent", status: "ARCHIVED", members: [],
            _links: { unarchive: { href: "/api/v1/rosters/r-101/unarchive", method: "POST" } }
        };
        renderRosterUI(mockRoster);
        const unarchiveBtn = Array.from(document.querySelectorAll('button')).find(b => b.textContent === 'UNARCHIVE ROSTER');
        expect(unarchiveBtn).not.toBeNull();
        expect(unarchiveBtn.className).toContain('bg-blue-600');
    });

    it('GIVEN DRAFT roster THEN does NOT render UNARCHIVE ROSTER button', () => {
        const mockRoster = {
            id: "r-101", mapName: "Ascent", status: "DRAFT", members: [],
            _links: {}
        };
        renderRosterUI(mockRoster);
        const unarchiveBtn = Array.from(document.querySelectorAll('button')).find(b => b.textContent === 'UNARCHIVE ROSTER');
        expect(unarchiveBtn).toBeUndefined();
    });

    it('GIVEN empty DRAFT roster (members: []) THEN renders 5 EMPTY slot placeholders', () => {
        const mockRoster = {
            id: "r-101", mapName: "Ascent", status: "DRAFT", members: [],
            _links: { self: { href: "/api/v1/rosters/r-101", method: "GET" } }
        };
        renderRosterUI(mockRoster);
        const grid = document.getElementById('agents-grid');
        expect(grid.innerHTML).toContain('SLOT #1 EMPTY');
        expect(grid.innerHTML).toContain('SLOT #5 EMPTY');
    });

    it('GIVEN roster response with MISSING members field (malformed) THEN does not crash and renders empty slots', () => {
        const malformedRoster = {
            id: "r-101", mapName: "Ascent", status: "DRAFT",
            _links: { self: { href: "/api/v1/rosters/r-101", method: "GET" } }
        };
        expect(() => renderRosterUI(malformedRoster)).not.toThrow();
        expect(document.getElementById('agents-grid').innerHTML).toContain('SLOT #1 EMPTY');
    });
});

describe('Match submission result validation (no false success card)', () => {
    it('GIVEN a well-formed result THEN it is valid', () => {
        expect(isValidMatchResult({ matchId: 'm-1', deltaRR: 17, tierStatus: 'MAINTAINED' })).toBe(true);
    });

    it('GIVEN negative deltaRR THEN still valid', () => {
        expect(isValidMatchResult({ deltaRR: -12, tierStatus: 'DEMOTE' })).toBe(true);
    });

    it('GIVEN error body (no deltaRR/tierStatus) THEN invalid -> must NOT render green', () => {
        const errorBody = { _embedded: { errors: [{ message: 'Roster must be LOCKED' }] } };
        expect(isValidMatchResult(errorBody)).toBe(false);
    });

    it('GIVEN deltaRR missing or non-numeric THEN invalid', () => {
        expect(isValidMatchResult({ tierStatus: 'MAINTAINED' })).toBe(false);
        expect(isValidMatchResult({ deltaRR: 'not-a-number', tierStatus: 'MAINTAINED' })).toBe(false);
        expect(isValidMatchResult({ deltaRR: NaN, tierStatus: 'MAINTAINED' })).toBe(false);
    });

    it('GIVEN null/undefined body THEN invalid', () => {
        expect(isValidMatchResult(null)).toBe(false);
        expect(isValidMatchResult(undefined)).toBe(false);
        expect(isValidMatchResult({})).toBe(false);
    });
});

describe('resolveHalUrl (follow links, never rebuild routes)', () => {
    it('GIVEN an absolute cross-service href THEN used verbatim (frontend need not know the host)', () => {
        expect(resolveHalUrl('http://analytics.internal/api/v1/matches/submit'))
            .toBe('http://analytics.internal/api/v1/matches/submit');
        expect(resolveHalUrl('https://svc.gcp.example/submit'))
            .toBe('https://svc.gcp.example/submit');
    });

    it('GIVEN a service-relative href THEN prefixed with the roster service base', () => {
        const out = resolveHalUrl('/api/v1/rosters/r-101/lock');
        expect(out.endsWith('/api/v1/rosters/r-101/lock')).toBe(true);
        expect(out).not.toBe('/api/v1/rosters/r-101/lock'); // something was prefixed
    });
});

describe('Transfer Captain (HATEOAS + Re-GET + error handling)', () => {
    const rosterWithTransferLink = {
        id: 'r-101',
        captainId: 'p-001',
        mapName: 'Ascent',
        status: 'DRAFT',
        members: [
            { slot: 1, playerId: 'p-001', playerTag: 'ProGamer#EUW', agentKey: 'jett', roleType: 'CAPTAIN' },
            { slot: 2, playerId: 'p-002', playerTag: 'Tactician#UA', agentKey: 'omen', roleType: 'PLAYER' }
        ],
        _links: {
            self: { href: '/api/v1/rosters/r-101', method: 'GET' },
            transfer_captain: { href: '/api/v1/rosters/r-101/captain', method: 'PUT' }
        }
    };

    beforeEach(() => {
        const store = new Map([['jwt_token', 'test-jwt-token']]);
        vi.stubGlobal('localStorage', {
            getItem: (key) => (store.has(key) ? store.get(key) : null),
            setItem: (key, val) => store.set(key, String(val)),
            removeItem: (key) => store.delete(key),
            clear: () => store.clear()
        });
        document.body.innerHTML = `
            <div id="env-mode-badge"></div>
            <div id="auth-box"></div>
            <div id="user-select"></div>
            <div id="roster-header"></div>
            <div id="agents-grid"></div>
            <div id="hateoas-actions"></div>
        `;
        vi.restoreAllMocks();
    });

    it('GIVEN _links.transfer_captain THEN renders button only for non-captain members', () => {
        renderRosterUI(rosterWithTransferLink);
        const btnP2 = document.querySelector('[data-transfer-captain="p-002"]');
        const btnP1 = document.querySelector('[data-transfer-captain="p-001"]');
        expect(btnP2).not.toBeNull();
        expect(btnP1).toBeNull();
    });

    it('GIVEN NO _links.transfer_captain THEN does NOT render transfer button', () => {
        const noTransferRoster = { ...rosterWithTransferLink, _links: {} };
        renderRosterUI(noTransferRoster);
        expect(document.querySelector('[data-transfer-captain="p-002"]')).toBeNull();
    });

    it('GIVEN 200 OK on PUT /captain THEN performs Re-GET via loadRoster()', async () => {
        const updatedRoster = {
            ...rosterWithTransferLink,
            captainId: 'p-002',
            _links: { self: { href: '/api/v1/rosters/r-101', method: 'GET' } }
        };

        const fetchMock = vi.fn()
            // initial loadRoster() call to populate currentRoster
            .mockResolvedValueOnce({ ok: true, status: 200, json: async () => rosterWithTransferLink })
            // put /api/v1/rosters/r-101/captain
            .mockResolvedValueOnce({ ok: true, status: 200, json: async () => ({}) })
            // re-get via loadRoster()
            .mockResolvedValueOnce({ ok: true, status: 200, json: async () => updatedRoster });

        global.fetch = fetchMock;

        await loadRoster();
        await expect(transferCaptain('p-002')).resolves.toBeUndefined();

        expect(fetchMock).toHaveBeenCalledTimes(3);
        expect(fetchMock.mock.calls[1][0]).toContain('/api/v1/rosters/r-101/captain');
        expect(fetchMock.mock.calls[1][1].method).toBe('PUT');
    });

    it.each([
        [400, 'BAD_REQUEST', 'New captain must be a member of this roster'],
        [403, 'FORBIDDEN_CAPTAIN_ONLY', 'Only the current captain can transfer captaincy'],
        [409, 'ROSTER_LOCKED', 'Cannot transfer captain on a locked or archived roster']
    ])('GIVEN %i error from API THEN throws error message and skips Re-GET', async (status, code, message) => {
        const fetchMock = vi.fn()
            .mockResolvedValueOnce({ ok: true, status: 200, json: async () => rosterWithTransferLink })
            .mockResolvedValueOnce({ ok: false, status, json: async () => ({ code, message }) });

        global.fetch = fetchMock;

        await loadRoster();
        await expect(transferCaptain('p-002')).rejects.toThrow(message);
        expect(fetchMock).toHaveBeenCalledTimes(2); // re-get must not be called
    });
});
