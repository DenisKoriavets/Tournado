-- Presentation dataset for the final defense demo (docs/final-presentation.md).
-- Opt-in only: FLYWAY_LOCATIONS=classpath:db/migration,classpath:db/presentation on a CLEAN database
-- (docker compose down -v). Never enable in production. Not meant to be combined with classpath:db/demo.
--
-- Timestamps are relative to the moment this script runs, so start the stack 30-120 minutes before the demo.
--
-- Story (organizer persona "Максим Коваль" from docs/requirements.md §1.1):
--   T1 "Зимовий кубок кампусу — CS2"     CHECK_IN_ACTIVE: 7 teams, 6 checked in, Lutsk Panthers did not.
--                                          Live: organizer generates the bracket -> no-show excluded, 2 byes.
--   T2 "Студентська ліга CS2 — плей-оф"  IN_PROGRESS: semi 1 Kyiv Wolves vs Dnipro Rockets is PENDING
--                                          (no ready deadline yet, so it waits for the demo), semi 2 is
--                                          finished 13:7 and Lviv Lions already sit in the final.
--                                          Live: Ready Check -> veto -> connect -> scores differ -> dispute -> AI.
--   T3 "Осінній кубок кампусу — CS2"     COMPLETED: full bracket with scores, podium, CSV export.
--   T4, T5                               REGISTRATION_OPEN Brawl Stars / Chess.com cups for a lively catalog.
--   T6 "Brawl Stars: зимова ліга трійок — фінал" IN_PROGRESS: Gem Hunters vs Brawl Rookies is PENDING.
--                                          Live: Ready Check -> veto -> room code -> 1:0 vs 0:1 -> dispute -> AI.
-- Dispute screenshots (real in-game screens, kept out of git): CS2 13-2 Mirage -> Kyiv Wolves / Dnipro Rockets
-- rosters; Brawl Stars VICTORY screen -> Gem Hunters / Brawl Rookies rosters.
-- No IN_PROGRESS Chess.com match is seeded on purpose: the sync scheduler would poll Chess.com for fake
-- usernames and raise CHESS_SYNC_UNAVAILABLE banners during the demo.
--
-- Logins (magic link via Mailpit, http://localhost:8025):
--   organizer  maksym.koval@demo.tournado.ua
--   captains   wolfie@ (Kyiv Wolves), rocketman@ (Dnipro Rockets), gemhunters@ (Gem Hunters),
--              rookies@ (Brawl Rookies), other teams <captain nickname>@demo.tournado.ua

DROP TABLE IF EXISTS pg_temp.presentation_roster;
CREATE TEMPORARY TABLE presentation_roster (
    team_no INTEGER PRIMARY KEY,
    team_name VARCHAR(100) NOT NULL,
    discipline VARCHAR(32) NOT NULL DEFAULT 'CS2',
    captain_email VARCHAR(255) NULL,
    nicknames TEXT[] NOT NULL
);

-- Teams 1-2 and 12-13 match the nicknames on the dispute screenshots in ai-service/resources/demo/real/:
-- real in-game screens (CS2 13-2 end of match, Brawl Stars VICTORY) with player nicknames replaced by these.
INSERT INTO presentation_roster (team_no, team_name, discipline, captain_email, nicknames)
VALUES
    (1,  'Kyiv Wolves',    'CS2', NULL,
         ARRAY['wolfie', 'grey_fang', 'howl', 'alpha_kyiv', 'moonrise']),
    (2,  'Dnipro Rockets', 'CS2', NULL,
         ARRAY['rocketman', 'booster', 'nozzle', 'orbit_dp', 'apogee']),
    (12, 'Gem Hunters',    'BRAWL_STARS', 'gemhunters@demo.tournado.ua',
         ARRAY['1K Challenge', 'gem_master', 'ismailusta']),
    (13, 'Brawl Rookies',  'BRAWL_STARS', 'rookies@demo.tournado.ua',
         ARRAY['julisususu21', 'pinkyboo', 'cool guy']);

INSERT INTO presentation_roster (team_no, team_name, nicknames)
VALUES
    (3,  'Lviv Lions',        ARRAY['leo_aim', 'mane', 'roar_lviv', 'pride', 'savanna']),
    (4,  'Kharkiv Phoenix',   ARRAY['phoenix_k', 'ember', 'ashfall', 'rebirth', 'flare_kh']),
    (5,  'Odesa Sharks',      ARRAY['shark_bite', 'fin', 'deep_blue', 'reef', 'tide_od']),
    (6,  'Poltava Falcons',   ARRAY['falco', 'talon', 'skydive', 'swoop', 'hawk_eye']),
    (7,  'Vinnytsia Vipers',  ARRAY['viper', 'venom', 'fangs_vn', 'coil', 'hiss']),
    (8,  'Chernihiv Bears',   ARRAY['grizzly', 'honeypot', 'den_ch', 'pawz', 'kodiak']),
    (9,  'Night Owls',        ARRAY['owl_eyes', 'hoot', 'midnight', 'nocturne', 'feather']),
    (10, 'Ternopil Titans',   ARRAY['atlas', 'kronos', 'titan_tr', 'colossus', 'hyperion']),
    (11, 'Lutsk Panthers',    ARRAY['panther', 'onyx', 'prowl', 'shadowcat', 'jaguar']);

-- Users: id 44444444-0001-...-0000000TTPPP (TT = team, PPP = player); player 1 is the captain.
INSERT INTO users (id, email, steam_id, display_name)
VALUES ('44444444-0001-4000-8000-000000000000', 'maksym.koval@demo.tournado.ua', NULL, 'Максим Коваль')
ON CONFLICT (id) DO NOTHING;

INSERT INTO users (id, email, steam_id, supercell_player_tag, display_name)
SELECT
    ('44444444-0001-4000-8000-0000000' || lpad(r.team_no::text, 2, '0') || lpad(n.player_no::text, 3, '0'))::uuid,
    CASE
        WHEN n.player_no = 1 THEN COALESCE(r.captain_email, n.nickname || '@demo.tournado.ua')
        -- users need an e-mail or a Steam ID (chk_users_at_least_one_auth); Brawl Stars players have no Steam ID
        WHEN r.discipline = 'BRAWL_STARS'
            THEN 'player.' || lpad(r.team_no::text, 2, '0') || lpad(n.player_no::text, 3, '0') || '@demo.tournado.ua'
    END,
    CASE WHEN r.discipline = 'CS2'
        THEN '765611980000' || lpad(r.team_no::text, 2, '0') || lpad(n.player_no::text, 3, '0') END,
    CASE WHEN r.discipline = 'BRAWL_STARS'
        THEN '#' || upper(substr(md5(r.team_no::text || '/' || n.player_no::text), 1, 8)) END,
    n.nickname
FROM presentation_roster r
CROSS JOIN LATERAL unnest(r.nicknames) WITH ORDINALITY AS n(nickname, player_no)
ON CONFLICT (id) DO NOTHING;

-- Teams: id 44444444-0002-...-0000000000TT.
INSERT INTO teams (id, name, discipline, captain_id)
SELECT
    ('44444444-0002-4000-8000-0000000000' || lpad(r.team_no::text, 2, '0'))::uuid,
    r.team_name,
    r.discipline,
    ('44444444-0001-4000-8000-0000000' || lpad(r.team_no::text, 2, '0') || '001')::uuid
FROM presentation_roster r
ON CONFLICT (id) DO NOTHING;

INSERT INTO team_members (team_id, user_id, joined_at)
SELECT
    ('44444444-0002-4000-8000-0000000000' || lpad(r.team_no::text, 2, '0'))::uuid,
    ('44444444-0001-4000-8000-0000000' || lpad(r.team_no::text, 2, '0') || lpad(n.player_no::text, 3, '0'))::uuid,
    CURRENT_TIMESTAMP - INTERVAL '40 days'
FROM presentation_roster r
CROSS JOIN LATERAL unnest(r.nicknames) WITH ORDINALITY AS n(nickname, player_no)
ON CONFLICT (team_id, user_id) DO NOTHING;

-- Tournaments: id 44444444-0003-...-00000000000N.
INSERT INTO tournaments (
    id, name, description, discipline, format, slot_limit, status,
    registration_deadline_at, check_in_opens_at, start_time_at, cs2_server_connect,
    created_by_user_id, auto_start_attempted_at
)
VALUES
    (
        '44444444-0003-4000-8000-000000000001',
        'Зимовий кубок кампусу — CS2',
        'Відкритий турнір 5v5 для студентських команд. Усі матчі Best of 1, вето карт у кімнаті матчу. '
            || 'Перекличка відкривається за 30 хвилин до старту: команди без Check-in вибувають автоматично.',
        'CS2', 'SINGLE_ELIMINATION', 8, 'CHECK_IN_ACTIVE',
        CURRENT_TIMESTAMP - INTERVAL '2 hours',
        CURRENT_TIMESTAMP - INTERVAL '20 minutes',
        CURRENT_TIMESTAMP + INTERVAL '4 hours',
        'connect 10.20.0.15:27015; password winter_cup',
        '44444444-0001-4000-8000-000000000000',
        NULL
    ),
    (
        '44444444-0003-4000-8000-000000000002',
        'Студентська ліга CS2 — плей-оф',
        'Плей-оф осіннього сезону ліги: чотири найкращі команди регулярного сезону. Best of 1, '
            || 'спірні результати розглядає організатор зі скріншотом табло.',
        'CS2', 'SINGLE_ELIMINATION', 8, 'IN_PROGRESS',
        CURRENT_TIMESTAMP - INTERVAL '1 day',
        CURRENT_TIMESTAMP - INTERVAL '90 minutes',
        CURRENT_TIMESTAMP - INTERVAL '60 minutes',
        'connect 10.20.0.16:27015; password league_po',
        '44444444-0001-4000-8000-000000000000',
        CURRENT_TIMESTAMP - INTERVAL '60 minutes'
    ),
    (
        '44444444-0003-4000-8000-000000000003',
        'Осінній кубок кампусу — CS2',
        'Перший турнір сезону. Підсумки та склади призерів вивантажено у звіт для студентської ради.',
        'CS2', 'SINGLE_ELIMINATION', 8, 'COMPLETED',
        CURRENT_TIMESTAMP - INTERVAL '31 days',
        CURRENT_TIMESTAMP - INTERVAL '30 days 1 hour',
        CURRENT_TIMESTAMP - INTERVAL '30 days',
        'connect 10.20.0.15:27015; password autumn_cup',
        '44444444-0001-4000-8000-000000000000',
        CURRENT_TIMESTAMP - INTERVAL '30 days'
    ),
    (
        '44444444-0003-4000-8000-000000000004',
        'Brawl Stars: новорічний турнір трійок',
        'Турнір 3v3 у Friendly Battle. Карти банять капітани в кімнаті матчу, код кімнати видається там само.',
        'BRAWL_STARS', 'SINGLE_ELIMINATION', 16, 'REGISTRATION_OPEN',
        CURRENT_TIMESTAMP + INTERVAL '5 days',
        CURRENT_TIMESTAMP + INTERVAL '5 days 2 hours',
        CURRENT_TIMESTAMP + INTERVAL '5 days 2 hours 30 minutes',
        NULL,
        '44444444-0001-4000-8000-000000000000',
        NULL
    ),
    (
        '44444444-0003-4000-8000-000000000005',
        'Шаховий рапід 10+0 на Chess.com',
        'Особистий турнір 1v1. Посилання на партію з''являється в кімнаті матчу, результат імпортується з Chess.com автоматично.',
        'CHESS', 'SINGLE_ELIMINATION', 16, 'REGISTRATION_OPEN',
        CURRENT_TIMESTAMP + INTERVAL '7 days',
        CURRENT_TIMESTAMP + INTERVAL '7 days 1 hour',
        CURRENT_TIMESTAMP + INTERVAL '7 days 1 hour 30 minutes',
        NULL,
        '44444444-0001-4000-8000-000000000000',
        NULL
    ),
    (
        '44444444-0003-4000-8000-000000000006',
        'Brawl Stars: зимова ліга трійок — фінал',
        'Фінал ліги 3v3 у Friendly Battle. Капітани банять карти в кімнаті матчу, код кімнати вводить капітан. '
            || 'Результат підтверджують обидва капітани; при розбіжності — спір зі скріншотом екрана результату.',
        'BRAWL_STARS', 'SINGLE_ELIMINATION', 8, 'IN_PROGRESS',
        CURRENT_TIMESTAMP - INTERVAL '2 days',
        CURRENT_TIMESTAMP - INTERVAL '50 minutes',
        CURRENT_TIMESTAMP - INTERVAL '30 minutes',
        NULL,
        '44444444-0001-4000-8000-000000000000',
        CURRENT_TIMESTAMP - INTERVAL '30 minutes'
    )
ON CONFLICT (id) DO NOTHING;

INSERT INTO tournament_map_pool (tournament_id, map_name, sort_order)
SELECT t.id, m.map_name, (m.ord - 1)::int
FROM tournaments t
CROSS JOIN LATERAL unnest(
    ARRAY['de_mirage', 'de_inferno', 'de_nuke', 'de_ancient', 'de_anubis', 'de_dust2', 'de_vertigo']
) WITH ORDINALITY AS m(map_name, ord)
WHERE t.id IN (
    '44444444-0003-4000-8000-000000000001',
    '44444444-0003-4000-8000-000000000002',
    '44444444-0003-4000-8000-000000000003'
)
ON CONFLICT (tournament_id, map_name) DO NOTHING;

INSERT INTO tournament_map_pool (tournament_id, map_name, sort_order)
SELECT t.id, m.map_name, (m.ord - 1)::int
FROM tournaments t
CROSS JOIN LATERAL unnest(
    ARRAY['Shooting Star', 'Backyard Bowl', 'Hard Rock Mine', 'Dueling Beetles', 'Ring of Fire']
) WITH ORDINALITY AS m(map_name, ord)
WHERE t.id IN ('44444444-0003-4000-8000-000000000004', '44444444-0003-4000-8000-000000000006')
ON CONFLICT (tournament_id, map_name) DO NOTHING;

-- Registrations: id 44444444-0006-...-0000000TTTNN (T = tournament, N = team).
INSERT INTO registrations (id, tournament_id, team_id, status, registered_at, checked_in_at)
SELECT
    ('44444444-0006-4000-8000-0000000' || lpad(x.tournament_no::text, 3, '0') || lpad(x.team_no::text, 2, '0'))::uuid,
    ('44444444-0003-4000-8000-00000000000' || x.tournament_no)::uuid,
    ('44444444-0002-4000-8000-0000000000' || lpad(x.team_no::text, 2, '0'))::uuid,
    x.status,
    CURRENT_TIMESTAMP - x.registered_ago,
    CASE WHEN x.status = 'CHECKED_IN' THEN CURRENT_TIMESTAMP - x.checked_in_ago END
FROM (
    VALUES
        -- T1: six teams checked in, Lutsk Panthers (11) never did.
        (1, 5,  'CHECKED_IN', INTERVAL '6 days',      INTERVAL '18 minutes'),
        (1, 6,  'CHECKED_IN', INTERVAL '5 days',      INTERVAL '17 minutes'),
        (1, 7,  'CHECKED_IN', INTERVAL '5 days',      INTERVAL '15 minutes'),
        (1, 8,  'CHECKED_IN', INTERVAL '4 days',      INTERVAL '12 minutes'),
        (1, 9,  'CHECKED_IN', INTERVAL '3 days',      INTERVAL '9 minutes'),
        (1, 10, 'CHECKED_IN', INTERVAL '2 days',      INTERVAL '4 minutes'),
        (1, 11, 'REGISTERED', INTERVAL '2 days',      NULL::interval),
        -- T2: play-off four.
        (2, 1,  'CHECKED_IN', INTERVAL '10 days',     INTERVAL '80 minutes'),
        (2, 2,  'CHECKED_IN', INTERVAL '10 days',     INTERVAL '78 minutes'),
        (2, 3,  'CHECKED_IN', INTERVAL '10 days',     INTERVAL '75 minutes'),
        (2, 4,  'CHECKED_IN', INTERVAL '10 days',     INTERVAL '70 minutes'),
        -- T3: finished autumn cup.
        (3, 3,  'CHECKED_IN', INTERVAL '35 days',     INTERVAL '30 days 20 minutes'),
        (3, 5,  'CHECKED_IN', INTERVAL '35 days',     INTERVAL '30 days 20 minutes'),
        (3, 4,  'CHECKED_IN', INTERVAL '34 days',     INTERVAL '30 days 15 minutes'),
        (3, 2,  'CHECKED_IN', INTERVAL '33 days',     INTERVAL '30 days 10 minutes'),
        -- T6: Brawl Stars final.
        (6, 12, 'CHECKED_IN', INTERVAL '4 days',      INTERVAL '45 minutes'),
        (6, 13, 'CHECKED_IN', INTERVAL '4 days',      INTERVAL '40 minutes')
) AS x(tournament_no, team_no, status, registered_ago, checked_in_ago)
ON CONFLICT (tournament_id, team_id) DO NOTHING;

-- US-14: rosters are frozen at the registration deadline, so every seeded registration has its snapshot.
INSERT INTO registration_roster_snapshots (registration_id, user_id, display_name, game_identifier, is_captain, snapshotted_at)
SELECT reg.id, u.id, u.display_name,
       CASE WHEN tm.discipline = 'BRAWL_STARS' THEN u.supercell_player_tag ELSE u.steam_id END,
       (u.id = tm.captain_id), t.registration_deadline_at
FROM registrations reg
JOIN tournaments t ON t.id = reg.tournament_id
JOIN teams tm ON tm.id = reg.team_id
JOIN team_members m ON m.team_id = tm.id
JOIN users u ON u.id = m.user_id
WHERE reg.id::text LIKE '44444444-0006-%'
ON CONFLICT (registration_id, user_id) DO NOTHING;

-- Brackets (T2, T3) with 4 teams = 2 rounds.
INSERT INTO brackets (id, tournament_id, type, total_rounds, generated_at)
VALUES
    ('44444444-0004-4000-8000-000000000002', '44444444-0003-4000-8000-000000000002', 'SINGLE_ELIMINATION', 2,
     CURRENT_TIMESTAMP - INTERVAL '60 minutes'),
    ('44444444-0004-4000-8000-000000000003', '44444444-0003-4000-8000-000000000003', 'SINGLE_ELIMINATION', 2,
     CURRENT_TIMESTAMP - INTERVAL '30 days'),
    ('44444444-0004-4000-8000-000000000006', '44444444-0003-4000-8000-000000000006', 'SINGLE_ELIMINATION', 1,
     CURRENT_TIMESTAMP - INTERVAL '30 minutes')
ON CONFLICT (id) DO NOTHING;

INSERT INTO matches (
    id, tournament_id, bracket_id, round_number, match_order, team1_id, team2_id, winner_team_id,
    status, is_bye, team1_ready, team2_ready, decided_map, team1_score, team2_score
)
VALUES
    -- T2 semi 1: Kyiv Wolves vs Dnipro Rockets, waits for the live Ready Check.
    ('44444444-0005-4000-8000-000000000201', '44444444-0003-4000-8000-000000000002', '44444444-0004-4000-8000-000000000002',
     1, 1, '44444444-0002-4000-8000-000000000001', '44444444-0002-4000-8000-000000000002', NULL,
     'PENDING', FALSE, FALSE, FALSE, NULL, NULL, NULL),
    -- T2 semi 2: Lviv Lions 13:7 Kharkiv Phoenix, closed by matching captain scores (US-28).
    ('44444444-0005-4000-8000-000000000202', '44444444-0003-4000-8000-000000000002', '44444444-0004-4000-8000-000000000002',
     1, 2, '44444444-0002-4000-8000-000000000003', '44444444-0002-4000-8000-000000000004', '44444444-0002-4000-8000-000000000003',
     'COMPLETED', FALSE, TRUE, TRUE, 'de_ancient', 13, 7),
    -- T2 final: Lviv Lions wait for the semi 1 winner (match order 2 feeds the team2 slot).
    ('44444444-0005-4000-8000-000000000203', '44444444-0003-4000-8000-000000000002', '44444444-0004-4000-8000-000000000002',
     2, 1, NULL, '44444444-0002-4000-8000-000000000003', NULL,
     'PENDING', FALSE, FALSE, FALSE, NULL, NULL, NULL),

    -- T3 semi 1: Lviv Lions 13:10 Odesa Sharks.
    ('44444444-0005-4000-8000-000000000301', '44444444-0003-4000-8000-000000000003', '44444444-0004-4000-8000-000000000003',
     1, 1, '44444444-0002-4000-8000-000000000003', '44444444-0002-4000-8000-000000000005', '44444444-0002-4000-8000-000000000003',
     'COMPLETED', FALSE, TRUE, TRUE, 'de_mirage', 13, 10),
    -- T3 semi 2: Kharkiv Phoenix 8:13 Dnipro Rockets.
    ('44444444-0005-4000-8000-000000000302', '44444444-0003-4000-8000-000000000003', '44444444-0004-4000-8000-000000000003',
     1, 2, '44444444-0002-4000-8000-000000000004', '44444444-0002-4000-8000-000000000002', '44444444-0002-4000-8000-000000000002',
     'COMPLETED', FALSE, TRUE, TRUE, 'de_nuke', 8, 13),
    -- T3 final: Lviv Lions 13:11 Dnipro Rockets.
    ('44444444-0005-4000-8000-000000000303', '44444444-0003-4000-8000-000000000003', '44444444-0004-4000-8000-000000000003',
     2, 1, '44444444-0002-4000-8000-000000000003', '44444444-0002-4000-8000-000000000002', '44444444-0002-4000-8000-000000000003',
     'COMPLETED', FALSE, TRUE, TRUE, 'de_inferno', 13, 11),

    -- T6 final: Gem Hunters vs Brawl Rookies, waits for the live Ready Check.
    ('44444444-0005-4000-8000-000000000601', '44444444-0003-4000-8000-000000000006', '44444444-0004-4000-8000-000000000006',
     1, 1, '44444444-0002-4000-8000-000000000012', '44444444-0002-4000-8000-000000000013', NULL,
     'PENDING', FALSE, FALSE, FALSE, NULL, NULL, NULL)
ON CONFLICT (id) DO NOTHING;

INSERT INTO match_credentials (match_id, cs2_connect_string)
VALUES
    ('44444444-0005-4000-8000-000000000202', 'connect 10.20.0.16:27015; password league_po'),
    ('44444444-0005-4000-8000-000000000301', 'connect 10.20.0.15:27015; password autumn_cup'),
    ('44444444-0005-4000-8000-000000000302', 'connect 10.20.0.15:27015; password autumn_cup'),
    ('44444444-0005-4000-8000-000000000303', 'connect 10.20.0.15:27015; password autumn_cup')
ON CONFLICT (match_id) DO NOTHING;

-- Both captains of every finished match reported the same score (US-27 / US-28).
INSERT INTO score_submissions (match_id, team_id, submitted_by_user_id, team1_score, team2_score, submitted_at)
SELECT
    mt.id,
    side.team_id,
    tm.captain_id,
    mt.team1_score,
    mt.team2_score,
    mt.updated_at
FROM matches mt
CROSS JOIN LATERAL (VALUES (mt.team1_id), (mt.team2_id)) AS side(team_id)
JOIN teams tm ON tm.id = side.team_id
WHERE mt.id::text LIKE '44444444-0005-%' AND mt.status = 'COMPLETED'
ON CONFLICT (match_id, team_id) DO NOTHING;

-- T3 podium exactly as BracketService#finalizeTournamentStandings stores it: champion, runner-up,
-- loser of semi-final 1.
INSERT INTO tournament_standings (tournament_id, team_id, rank_place, created_at)
VALUES
    ('44444444-0003-4000-8000-000000000003', '44444444-0002-4000-8000-000000000003', 1, CURRENT_TIMESTAMP - INTERVAL '30 days'),
    ('44444444-0003-4000-8000-000000000003', '44444444-0002-4000-8000-000000000002', 2, CURRENT_TIMESTAMP - INTERVAL '30 days'),
    ('44444444-0003-4000-8000-000000000003', '44444444-0002-4000-8000-000000000005', 3, CURRENT_TIMESTAMP - INTERVAL '30 days')
ON CONFLICT (tournament_id, team_id) DO NOTHING;

DROP TABLE IF EXISTS pg_temp.presentation_roster;
