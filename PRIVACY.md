# Privacy Policy

Brass Pawn keeps training progress and offline games on your device. Online play
uses our game service to match players, referee games and keep online records.

## Online data

On iPhone, iPad and Mac, Game Center signs an identity proof at login. Our
service verifies it and uses a hash of the player identifier for the account.
Android players can use a device key or connect Google Play Games. When connected, the service verifies a single-use Google authorization code, hashes the verified player identifier, and uses the game profile name as the initial nickname. Disconnecting returns the player to their device account. The service stores player nicknames, ratings for
each clock, rankings, friend requests and friendships. Public and private games
use the same service. For games played on the updated server, the service
stores the participants, moves, clock readings and result. Only participants
can retrieve their game history. On Apple devices, players can delete their online account under Multiplayer → Profile. This also removes their archived games from both participants’ histories.

Presence is visible to other players and expires after five minutes. You can
turn it off under Multiplayer → Profile on Apple devices. Friend game offers expire after two minutes. On Apple devices, you can allow Brass Pawn to show your Game Center friends alongside friends added in the app. While you share your online status, the server temporarily receives hashed identifiers for those friends to verify mutual game invitations. It never reads your device contacts. Online data
is used to operate the game. The app contains no ads or third-party trackers.

## Today

The Today screen shows the games from the top chess events. When you open it,
the app downloads `https://brasspawn.com/media/feed/v1/latest.json`, and as you
scroll back through earlier days, one file for each of them from the same place.
They are the same files for everybody. Nothing is downloaded at launch, in the
background, or at any other time. The App Clip, opened from a story's link on
the site, downloads that one story's file the same way, and leaves the story's
name — nothing else — where the app, if you install it, will find it and open on it.

The request carries no account, no identifier, no cookie and no information
about you or your device beyond what any web request needs to be answered: your
IP address, which reaches Amazon CloudFront, the service that delivers the site.
We keep no logs of these requests — CloudFront and S3 access logging are off —
and nothing is recorded about who downloaded the file or when. The last copy is
kept on your device so the screen works offline.

The stories in it are written by us from public facts: the moves and results of
official broadcasts, relayed by Lichess, and evaluations by Stockfish.

## Purchases

Subscriptions and the one-off unlock are handled entirely by the App Store. We
never see your payment details; the app only asks the App Store whether a
purchase is active.

## Chess data

The bundled puzzles and games come from the Lichess database, released into the
public domain (CC0), and from positions generated on our own machines. They
contain no personal information: the imported games keep the two players'
ratings and moves, and not their usernames.

## Children

Outside online play the app collects no data at all. Online play is through
Game Center, whose age settings Apple applies; our service keeps only what
*Who is online* and *Friends* describe — who is online, for five minutes, and
the friends you make, until they are removed — as scrambled codes and Game
Center nicknames, never a name, an e-mail address or an Apple Account. It shows no adverts and links out only to the source repository, this
site and the licence text.

## Contact

Questions about this policy, or a request about your data:
privacy@brasspawn.com. Anything else: support@brasspawn.com. The source is at
https://github.com/minchopm/chess-trainer, where an issue is also read.
