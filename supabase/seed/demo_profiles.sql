-- ===========================================================================
-- MakeOut :: demo profile seed (v0.8.1)
--
-- 50 demo profiles x 2 photos. Profiles 1-18 shipped in v0.4.0 and are
-- unchanged apart from the seed-version stamp; 19-50 are new in v0.8.1.
--
-- Purpose: give a fresh project enough real, approved profiles to exercise
-- discovery honestly. These are fixtures, not members:
--   * deterministic UUIDs, idempotent upserts;
--   * is_demo = true and demo_seed_version = 'v0.8.1';
--   * approved primary photos in the private makeout-media bucket;
--   * NO fake likes, matches, conversations, messages, views or activity.
--
-- Run after supabase/seed.sql (interest catalogue) and after uploading the
-- matching images to storage. Discovery only shows these rows when
-- application_configuration.demo_profiles_enabled = true.
-- ===========================================================================

-- One transaction so the temporary staging table survives until commit.
begin;

create temporary table if not exists demo_seed_profiles (
    seq integer primary key,
    id uuid not null,
    display_name text not null,
    birth_date date not null,
    gender public.gender_identity not null,
    intent public.discovery_intent not null,
    bio text not null,
    height_cm smallint,
    marital_status public.marital_status,
    zodiac text,
    city text not null,
    last_lat double precision not null,
    last_lng double precision not null,
    profession text,
    ideal_sunday text,
    relationship_goals text[] not null default '{}',
    interests text[] not null default '{}',
    is_premium boolean not null default false,
    is_verified boolean not null default false
) on commit drop;

truncate demo_seed_profiles;

insert into demo_seed_profiles (
    seq, id, display_name, birth_date, gender, intent, bio, height_cm,
    marital_status, zodiac, city, last_lat, last_lng, profession,
    ideal_sunday, relationship_goals, interests, is_premium, is_verified
) values
(1,  'd0000000-0000-4000-8000-000000000001', 'Aarav',  '1997-04-12', 'man',   'dating',
 'Product designer. Flat white in one hand, sketchbook in the other. Ask me about typography or the best trek near Bangalore.',
 178, 'single', 'aries', 'Bengaluru', 12.97, 77.59, 'Product Designer',
 'A slow breakfast, a long walk, and finishing a book I started three weeks ago.',
 array['Long-term', 'Open to kids'], array['coffee','designing','trekking','technology','reading'], false, true),
(2,  'd0000000-0000-4000-8000-000000000002', 'Meera',  '1999-09-03', 'woman', 'both',
 'Copywriter by day, amateur baker by night. I will absolutely judge your playlist, kindly.',
 165, 'single', 'virgo', 'Bengaluru', 12.93, 77.62, 'Copywriter',
 'Farmers market, a new recipe, and a movie I have already seen twice.',
 array['Long-term'], array['writing','baking','indie','movies','pets'], false, false),
(3,  'd0000000-0000-4000-8000-000000000003', 'Kabir',  '1995-01-28', 'man',   'dating',
 'Architect. I like old buildings, new restaurants, and people who ask second questions.',
 183, 'single', 'aquarius', 'Mumbai', 19.07, 72.87, 'Architect',
 'Cycling the sea face before the city wakes up, then doing absolutely nothing.',
 array['Long-term', 'Marriage'], array['architecture','cycling','fine-dining','photography','jazz'], true, true),
(4,  'd0000000-0000-4000-8000-000000000004', 'Ananya', '1998-11-19', 'woman', 'friendship',
 'New to Mumbai and collecting people who know where to eat. Marketing by profession, overthinker by hobby.',
 160, 'single', 'scorpio', 'Mumbai', 19.11, 72.83, 'Marketing Manager',
 'A bookstore, a filter coffee, and no notifications.',
 array['Friendship'], array['street-food','reading','concerts','shopping','comedy'], false, false),
(5,  'd0000000-0000-4000-8000-000000000005', 'Rohan',  '1993-06-07', 'man',   'both',
 'Doctor, runner, terrible dancer. Looking for someone who can hold a conversation past midnight.',
 180, 'divorced', 'gemini', 'Delhi', 28.61, 77.21, 'Doctor',
 'A run in the park, lunch with my parents, and a nap that lasts too long.',
 array['Long-term', 'Open to kids'], array['running','gym','documentaries','cooking','travel'], false, true),
(6,  'd0000000-0000-4000-8000-000000000006', 'Ishita', '1998-02-14', 'woman', 'dating',
 'Data analyst. I will explain the graph. I promise it is interesting. Dog person, chai loyalist.',
 168, 'single', 'pisces', 'Delhi', 28.57, 77.24, 'Data Analyst',
 'A dog park, a board game, and an early dinner.',
 array['Long-term'], array['dogs','chai','board-games','technology','yoga'], false, false),
(7,  'd0000000-0000-4000-8000-000000000007', 'Dev',    '1996-08-23', 'man',   'dating',
 'Startup engineer. I cook better than I code, which is saying something. Weekend musician.',
 175, 'single', 'leo', 'Pune', 18.52, 73.86, 'Software Engineer',
 'A late breakfast, band practice, and a drive with no destination.',
 array['Long-term', 'Open to kids'], array['programming','cooking','rock','road-trips','gaming'], false, false),
(8,  'd0000000-0000-4000-8000-000000000008', 'Naina',  '2000-03-30', 'woman', 'both',
 'Final-year design student. Will drag you to an exhibition and then ask what you actually felt.',
 163, 'single', 'taurus', 'Pune', 18.49, 73.82, 'Design Student',
 'An exhibition, a long lunch, and sketching strangers in the park.',
 array['Friendship', 'Long-term'], array['drawing','designing','indie','thrifting','coffee'], false, false),
(9,  'd0000000-0000-4000-8000-000000000009', 'Arjun',  '1991-12-11', 'man',   'friendship',
 'Musician and sound engineer. My love language is sending you a song at 2 a.m.',
 177, 'single', 'sagittarius', 'Hyderabad', 17.39, 78.49, 'Sound Engineer',
 'A record store, biryani, and a rooftop with good company.',
 array['Friendship'], array['music','concerts','beer','movies','technology'], false, true),
(10, 'd0000000-0000-4000-8000-000000000010', 'Tara',   '1996-05-16', 'woman', 'dating',
 'Physiotherapist. I will notice your posture before your face. Sorry. Loves mountains and terrible puns.',
 170, 'single', 'cancer', 'Hyderabad', 17.42, 78.45, 'Physiotherapist',
 'A morning hike, a big lunch, and a nap under a fan.',
 array['Long-term', 'Marriage'], array['mountains','trekking','yoga','cooking','pets'], false, false),
(11, 'd0000000-0000-4000-8000-000000000011', 'Vihaan', '1998-07-02', 'man',   'both',
 'Marine engineer, six months at sea and six on land. Collecting stories and good filter coffee.',
 181, 'single', 'libra', 'Chennai', 13.08, 80.27, 'Marine Engineer',
 'A long bike ride to the coast, a swim, and seafood.',
 array['Long-term'], array['beaches','cycling','swimming','photography','coffee'], false, false),
(12, 'd0000000-0000-4000-8000-000000000012', 'Sana',   '1994-10-08', 'woman', 'dating',
 'Lawyer who argues for a living and apologises for it after. Classical music, long walks, strong opinions.',
 166, 'single', 'scorpio', 'Chennai', 13.04, 80.24, 'Lawyer',
 'A Carnatic concert, a quiet dinner, and a walk by the beach.',
 array['Long-term', 'Open to kids'], array['classical','reading','beaches','fine-dining','theatre'], true, true),
(13, 'd0000000-0000-4000-8000-000000000013', 'Aditya', '1991-03-21', 'man',   'dating',
 'Chef. I cook for a living but still make instant noodles at midnight. Looking for a proper plus-one.',
 174, 'divorced', 'aries', 'Kolkata', 22.57, 88.36, 'Chef',
 'A market run, cooking for friends, and a film I have not seen.',
 array['Long-term'], array['cooking','street-food','movies','football','travel'], false, false),
(14, 'd0000000-0000-4000-8000-000000000014', 'Riya',   '2001-08-09', 'woman', 'both',
 'Journalism graduate. Will ask you three follow-up questions and remember your answers.',
 162, 'single', 'leo', 'Kolkata', 22.53, 88.33, 'Journalist',
 'A bookshop, a play, and cutting chai on the pavement.',
 array['Friendship', 'Long-term'], array['writing','reading','theatre','photography','street-food'], false, false),
(15, 'd0000000-0000-4000-8000-000000000015', 'Neil',   '1997-11-27', 'man',   'friendship',
 'Dive instructor. Half fish, half overgrown child. I will make you laugh and then make you swim.',
 179, 'single', 'pisces', 'Goa', 15.49, 73.83, 'Dive Instructor',
 'An early dive, a late lunch, and a sunset with no plan after it.',
 array['Friendship'], array['swimming','beaches','photography','music','camping'], false, true),
(16, 'd0000000-0000-4000-8000-000000000016', 'Zoya',   '1995-04-04', 'woman', 'dating',
 'Yoga teacher and part-time ceramicist. I believe in slow mornings and strong coffee.',
 169, 'single', 'taurus', 'Goa', 15.52, 73.79, 'Yoga Teacher',
 'A slow practice, a pottery wheel, and lunch that turns into dinner.',
 array['Long-term', 'Marriage'], array['yoga','painting','beaches','cooking','spirituality'], false, false),
(17, 'd0000000-0000-4000-8000-000000000017', 'Karan',  '1994-01-15', 'man',   'both',
 'History teacher. I can make any fort sound interesting. Looking for a travel partner with good snacks.',
 176, 'single', 'capricorn', 'Jaipur', 26.91, 75.79, 'History Teacher',
 'A fort before the crowds, a cold drink, and a rooftop at sunset.',
 array['Long-term'], array['history','travel','reading','photography','street-food'], false, false),
(18, 'd0000000-0000-4000-8000-000000000018', 'Diya',   '2000-06-25', 'woman', 'dating',
 'Fashion student. I sew, I thrift, I overcommit to plans. Tell me about the last thing that made you laugh.',
 164, 'single', 'cancer', 'Jaipur', 26.88, 75.81, 'Fashion Student',
 'A thrift market, a coffee, and finishing a sewing project before midnight.',
 array['Long-term', 'Friendship'], array['fashion','shopping','designing','coffee','dancing'], false, false),
(19, 'd0000000-0000-4000-8000-000000000019', 'Aisha',  '2000-01-09', 'woman', 'both',
 'Paediatric nurse. I have endless patience for children and none for bad chai. Cat person, early riser.',
 161, 'single', 'capricorn', 'Ahmedabad', 23.03, 72.58, 'Paediatric Nurse',
 'An early walk, a long nap, and dinner at my parents'' place.',
 array['Long-term', 'Open to kids'], array['pets','cooking','tea','reading','movies'], false, false),
(20, 'd0000000-0000-4000-8000-000000000020', 'Vikram', '1992-05-30', 'man',   'dating',
 'Civil engineer who builds bridges by day and plays badminton badly by night. Yes, I have opinions about concrete.',
 182, 'single', 'gemini', 'Ahmedabad', 23.00, 72.54, 'Civil Engineer',
 'A morning game, a heavy lunch, and driving somewhere with no plan.',
 array['Long-term', 'Marriage'], array['badminton','road-trips','cricket','street-food','gym'], false, true),
(21, 'd0000000-0000-4000-8000-000000000021', 'Priya',  '1997-09-14', 'woman', 'dating',
 'UX researcher. I ask why until you are tired of me. Then I ask one more. Loves solo travel and bad puns.',
 167, 'single', 'virgo', 'Kochi', 9.94, 76.28, 'UX Researcher',
 'A slow breakfast, a ferry ride, and a book I refuse to finish.',
 array['Long-term'], array['designing','solo-travel','coffee','reading','photography'], false, false),
(22, 'd0000000-0000-4000-8000-000000000022', 'Aravind', '1990-11-02', 'man',  'both',
 'College lecturer in physics. I will explain the monsoon with a diagram. Looking for someone curious.',
 171, 'single', 'scorpio', 'Kochi', 9.97, 76.23, 'Physics Lecturer',
 'A morning swim, filter coffee, and an argument about a documentary.',
 array['Long-term', 'Friendship'], array['documentaries','swimming','reading','tea','classical'], false, true),
(23, 'd0000000-0000-4000-8000-000000000023', 'Simran', '1998-04-18', 'woman', 'both',
 'Chartered accountant who is funnier than the job suggests. Big on live music, low on small talk.',
 165, 'single', 'aries', 'Chandigarh', 30.74, 76.79, 'Chartered Accountant',
 'A late brunch, a gig, and a drive back with the windows down.',
 array['Long-term', 'Open to kids'], array['concerts','indie','road-trips','coffee','comedy'], false, false),
(24, 'd0000000-0000-4000-8000-000000000024', 'Farhan', '1994-07-07', 'man',   'dating',
 'Logistics manager and weekend photographer. I will take too many pictures of you and regret nothing.',
 180, 'single', 'cancer', 'Lucknow', 26.86, 80.94, 'Logistics Manager',
 'A walk through the old city, kebabs, and a rooftop at dusk.',
 array['Long-term'], array['photography','street-food','travel','cricket','movies'], false, false),
(25, 'd0000000-0000-4000-8000-000000000025', 'Neha',   '1996-12-21', 'woman', 'dating',
 'Dentist with a soft spot for dessert. I floss, I judge, I move on. Looking for someone kind above all.',
 163, 'single', 'sagittarius', 'Lucknow', 26.83, 80.98, 'Dentist',
 'A long lunch, a museum, and something sweet on the way home.',
 array['Long-term', 'Marriage'], array['desserts','reading','theatre','shopping','coffee'], false, false),
(26, 'd0000000-0000-4000-8000-000000000026', 'Siddharth', '1993-02-11', 'man', 'dating',
 'Investment analyst. I read too much news and cook too much pasta. Ask me about my sourdough starter.',
 178, 'single', 'aquarius', 'Mumbai', 19.05, 72.90, 'Investment Analyst',
 'A market run, bread in the oven, and a film on the couch.',
 array['Long-term', 'Open to kids'], array['cooking','italian','movies','reading','running'], false, false),
(27, 'd0000000-0000-4000-8000-000000000027', 'Kavya',  '1999-06-08', 'woman', 'both',
 'Graphic designer and plant collector. My flat is 40% greenery and 60% unresolved layout files.',
 160, 'single', 'gemini', 'Indore', 22.73, 75.87, 'Graphic Designer',
 'A plant nursery, a long coffee, and designing something nobody asked for.',
 array['Friendship', 'Long-term'], array['designing','gardening','coffee','indie','drawing'], false, false),
(28, 'd0000000-0000-4000-8000-000000000028', 'Manish', '1989-10-25', 'man',   'dating',
 'Restaurateur. I have strong opinions about biryani and no time to be subtle about them.',
 174, 'divorced', 'scorpio', 'Indore', 22.70, 75.83, 'Restaurateur',
 'A kitchen I do not have to run, a long lunch, and a nap.',
 array['Long-term'], array['cooking','street-food','fine-dining','football','travel'], true, true),
(29, 'd0000000-0000-4000-8000-000000000029', 'Pooja',  '2001-03-03', 'woman', 'dating',
 'Architecture student, third year. I sketch buildings I cannot afford to visit. Tell me your favourite city.',
 162, 'single', 'pisces', 'Bhopal', 23.27, 77.42, 'Architecture Student',
 'A sketchbook, a heritage walk, and cutting chai.',
 array['Friendship', 'Long-term'], array['drawing','photography','tea','history','travel'], false, false),
(30, 'd0000000-0000-4000-8000-000000000030', 'Harsh',   '1995-08-16', 'man',   'friendship',
 'Fitness coach. Early gym, early dinner, terrible taste in action films. Looking for genuinely good friends.',
 183, 'single', 'leo', 'Delhi', 28.63, 77.19, 'Fitness Coach',
 'A heavy session, a protein shake, and a film with too many explosions.',
 array['Friendship'], array['gym','running','movies','console-gaming','fast-food'], false, false),
(31, 'd0000000-0000-4000-8000-000000000031', 'Sneha',   '1994-01-27', 'woman', 'dating',
 'HR consultant. I read people for a living, so please be interesting. Big on theatre and small on excuses.',
 168, 'single', 'aquarius', 'Pune', 18.50, 73.88, 'HR Consultant',
 'A play, a glass of wine, and a conversation that runs long.',
 array['Long-term', 'Open to kids'], array['theatre','reading','concerts','fine-dining','dancing'], false, true),
(32, 'd0000000-0000-4000-8000-000000000032', 'Rahul',   '1991-04-05', 'man',   'both',
 'Software architect, weekend cyclist. I have a spreadsheet for my cycling routes. I am aware.',
 176, 'single', 'aries', 'Bengaluru', 12.95, 77.63, 'Software Architect',
 'A ride before traffic, dosa for breakfast, and a nap that ruins the evening.',
 array['Long-term'], array['cycling','technology','coffee','road-trips','running'], false, false),
(33, 'd0000000-0000-4000-8000-000000000033', 'Ira',     '1997-10-12', 'woman', 'dating',
 'Paediatrician. Small humans, big days. I decompress with bad TV and very good cheese.',
 166, 'single', 'libra', 'Chennai', 13.06, 80.25, 'Paediatrician',
 'A slow morning, a beach walk, and dinner I did not cook.',
 array['Long-term', 'Open to kids'], array['web-series','beaches','italian','reading','yoga'], false, true),
(34, 'd0000000-0000-4000-8000-000000000034', 'Kunal',   '1996-07-19', 'man',   'friendship',
 'Sound engineer. I mix other people''s bands and my own terrible demos. Always up for a gig.',
 175, 'single', 'cancer', 'Hyderabad', 17.41, 78.47, 'Sound Engineer',
 'A soundcheck, a greasy dinner, and a set that runs too late.',
 array['Friendship'], array['concerts','rock','edm','beer','video-editing'], false, false),
(35, 'd0000000-0000-4000-8000-000000000035', 'Divya',   '1999-02-22', 'woman', 'both',
 'Marketing intern and part-time dance teacher. I will make you learn one step. One.',
 164, 'single', 'pisces', 'Mumbai', 19.09, 72.85, 'Dance Teacher',
 'A class in the morning, a beach in the evening, and dinner with too many people.',
 array['Friendship', 'Long-term'], array['dancing','bollywood','hip-hop','beaches','street-food'], false, false),
(36, 'd0000000-0000-4000-8000-000000000036', 'Omar',    '1993-09-09', 'man',   'dating',
 'Data scientist. I run models and I run slowly. Looking for someone who does not mind either.',
 177, 'single', 'virgo', 'Hyderabad', 17.44, 78.51, 'Data Scientist',
 'A run, a board game, and dinner ordered in.',
 array['Long-term'], array['technology','board-games','running','reading','pizza'], false, false),
(37, 'd0000000-0000-4000-8000-000000000037', 'Ayesha',  '1995-11-30', 'woman', 'dating',
 'Textile designer. I collect fabric I will never use and friends I will keep forever.',
 163, 'single', 'sagittarius', 'Jaipur', 26.90, 75.77, 'Textile Designer',
 'A fabric market, a long lunch, and a rooftop with cold drinks.',
 array['Long-term', 'Open to kids'], array['designing','shopping','photography','street-food','theatre'], false, false),
(38, 'd0000000-0000-4000-8000-000000000038', 'Nikhil',  '1990-06-14', 'man',   'both',
 'Airline pilot. Half my life in hotels, the other half looking for somewhere that feels like home.',
 181, 'single', 'gemini', 'Delhi', 28.59, 77.23, 'Airline Pilot',
 'A proper breakfast, a walk somewhere green, and no alarm for tomorrow.',
 array['Long-term'], array['travel','solo-travel','photography','cricket','fine-dining'], false, true),
(39, 'd0000000-0000-4000-8000-000000000039', 'Shreya',  '1998-08-01', 'woman', 'dating',
 'Pharmacist. I know what is in your medicine cabinet and I will not judge you. Maybe a little.',
 165, 'single', 'leo', 'Bengaluru', 12.99, 77.56, 'Pharmacist',
 'A yoga class, a farmers market, and cooking something ambitious.',
 array['Long-term'], array['yoga','cooking','vegetarian','reading','pets'], false, false),
(40, 'd0000000-0000-4000-8000-000000000040', 'Jai',     '1994-03-17', 'man',   'dating',
 'Video editor. I have seen your favourite film more times than you. Ask me which cut is best.',
 179, 'single', 'pisces', 'Kolkata', 22.55, 88.34, 'Video Editor',
 'A morning edit, a long lunch, and a film I have already seen twice.',
 array['Long-term', 'Open to kids'], array['movies','video-editing','documentaries','coffee','web-series'], false, false),
(41, 'd0000000-0000-4000-8000-000000000041', 'Ritu',    '1992-12-05', 'woman', 'both',
 'Café owner. I make the coffee and I remember your order. Fair warning: I will also remember your excuses.',
 164, 'single', 'sagittarius', 'Goa', 15.51, 73.81, 'Café Owner',
 'An early market run, a slow service, and dinner by the water.',
 array['Long-term', 'Friendship'], array['coffee','cooking','beaches','travel','pop'], false, true),
(42, 'd0000000-0000-4000-8000-000000000042', 'Sameer',  '1991-08-28', 'man',   'dating',
 'Mechanical engineer turned teacher. I fix things and explain things. Sometimes in that order.',
 174, 'divorced', 'capricorn', 'Kolkata', 22.59, 88.38, 'Teacher',
 'A cycle to the market, a nap, and dinner with my daughter.',
 array['Long-term'], array['cycling','reading','history','cooking','cricket'], false, false),
(43, 'd0000000-0000-4000-8000-000000000043', 'Nandini', '2000-09-23', 'woman', 'dating',
 'Literature student. I annotate paperbacks and overthink paragraphs. Yes, I will lend you a book.',
 161, 'single', 'libra', 'Pune', 18.53, 73.84, 'Literature Student',
 'A bookshop, a filter coffee, and a walk with no destination.',
 array['Friendship', 'Long-term'], array['reading','writing','coffee','theatre','indie'], false, false),
(44, 'd0000000-0000-4000-8000-000000000044', 'Varun',   '1997-01-06', 'man',   'both',
 'Chef de partie. I cook on the line all night and still make myself eggs at 2 a.m. Send snacks.',
 176, 'single', 'capricorn', 'Goa', 15.47, 73.85, 'Chef',
 'A swim, a nap, and cooking for people who will actually eat it.',
 array['Long-term', 'Friendship'], array['cooking','beaches','swimming','street-food','beer'], false, false),
(45, 'd0000000-0000-4000-8000-000000000045', 'Aarti',   '1993-05-11', 'woman', 'dating',
 'School teacher. I explain fractions for a living and still cannot explain my sleep schedule.',
 162, 'single', 'taurus', 'Guwahati', 26.15, 91.76, 'Teacher',
 'A long walk by the river, a warm lunch, and an early night.',
 array['Long-term', 'Marriage'], array['reading','tea','mountains','trekking','cooking'], false, false),
(46, 'd0000000-0000-4000-8000-000000000046', 'Yash',     '1995-10-02', 'man',   'dating',
 'Game developer. I build worlds for a living and still get lost in this one. Co-op partner wanted.',
 178, 'single', 'libra', 'Bengaluru', 12.92, 77.60, 'Game Developer',
 'A late start, a long session, and food that arrives in a box.',
 array['Long-term'], array['pc-gaming','console-gaming','programming','anime','pizza'], false, false),
(47, 'd0000000-0000-4000-8000-000000000047', 'Mahima',  '1996-04-27', 'woman', 'both',
 'Physiotherapist and weekend trekker. I will fix your back and then make you climb a hill.',
 167, 'single', 'taurus', 'Bhopal', 23.24, 77.39, 'Physiotherapist',
 'An early trail, a heavy lunch, and legs that refuse to move.',
 array['Long-term', 'Friendship'], array['trekking','mountains','yoga','gym','photography'], false, false),
(48, 'd0000000-0000-4000-8000-000000000048', 'Dhruv',   '1992-07-15', 'man',   'dating',
 'Sustainability consultant. I will gently audit your recycling. I promise I am fun at parties.',
 180, 'single', 'cancer', 'Ahmedabad', 23.01, 72.60, 'Sustainability Consultant',
 'A cycle, a farmers market, and cooking whatever looked good.',
 array['Long-term', 'Open to kids'], array['cycling','vegetarian','cooking','reading','gardening'], false, true),
(49, 'd0000000-0000-4000-8000-000000000049', 'Leela',   '1999-11-08', 'woman', 'dating',
 'Illustrator. I draw strangers on trains and give the drawings away. Ask me for one.',
 160, 'single', 'scorpio', 'Chandigarh', 30.72, 76.76, 'Illustrator',
 'A sketchbook, a train ride, and too much coffee.',
 array['Friendship', 'Long-term'], array['drawing','artificial-intelligence','coffee','indie','travel'], false, false),
(50, 'd0000000-0000-4000-8000-000000000050', 'Reyansh', '1990-02-19', 'man',   'both',
 'Product manager. I move meetings and occasionally move people. Looking for someone with their own thing going on.',
 183, 'single', 'aquarius', 'Mumbai', 19.13, 72.82, 'Product Manager',
 'A long run, a longer brunch, and a film I will fall asleep in.',
 array['Long-term'], array['running','fine-dining','movies','technology','travel'], false, false);

-- ---------------------------------------------------------------------------
-- Auth rows (confirmed, unguessable password; nobody signs in as a demo)
-- ---------------------------------------------------------------------------
insert into auth.users (
    id, instance_id, aud, role, email, encrypted_password, email_confirmed_at,
    created_at, updated_at, raw_app_meta_data, raw_user_meta_data,
    confirmation_token, email_change, email_change_token_new, recovery_token
)
select
    d.id,
    '00000000-0000-0000-0000-000000000000',
    'authenticated',
    'authenticated',
    'demo' || lpad(d.seq::text, 2, '0') || '@demo.makeout.invalid',
    crypt(gen_random_uuid()::text, gen_salt('bf')),
    now(),
    now() - interval '30 days',
    now(),
    '{"provider":"email","providers":["email"]}'::jsonb,
    jsonb_build_object('demo', true, 'seed_version', 'v0.8.1'),
    '', '', '', ''
from demo_seed_profiles d
on conflict (id) do nothing;

-- ---------------------------------------------------------------------------
-- Profiles
-- ---------------------------------------------------------------------------
insert into public.profiles (
    id, display_name, birth_date, gender, intent, bio, height_cm,
    marital_status, zodiac, city, last_lat, last_lng, location_updated_at,
    is_premium, is_verified, onboarding_completed, is_discoverable,
    discovery_paused, is_suspended, photo_approved_count, last_active_at,
    created_at, updated_at, profession, ideal_sunday, relationship_goals,
    is_demo, demo_seed_version
)
select
    d.id, d.display_name, d.birth_date, d.gender, d.intent, d.bio, d.height_cm,
    d.marital_status, d.zodiac, d.city, d.last_lat, d.last_lng, now(),
    d.is_premium, d.is_verified, true, true,
    false, false, 0,
    now() - make_interval(hours => d.seq * 3),
    now() - interval '30 days', now(),
    d.profession, d.ideal_sunday, d.relationship_goals,
    true, 'v0.8.1'
from demo_seed_profiles d
on conflict (id) do update set
    display_name = excluded.display_name,
    birth_date = excluded.birth_date,
    gender = excluded.gender,
    intent = excluded.intent,
    bio = excluded.bio,
    height_cm = excluded.height_cm,
    marital_status = excluded.marital_status,
    zodiac = excluded.zodiac,
    city = excluded.city,
    last_lat = excluded.last_lat,
    last_lng = excluded.last_lng,
    location_updated_at = excluded.location_updated_at,
    is_premium = excluded.is_premium,
    is_verified = excluded.is_verified,
    onboarding_completed = true,
    is_discoverable = true,
    discovery_paused = false,
    is_suspended = false,
    last_active_at = excluded.last_active_at,
    profession = excluded.profession,
    ideal_sunday = excluded.ideal_sunday,
    relationship_goals = excluded.relationship_goals,
    is_demo = true,
    demo_seed_version = 'v0.8.1',
    updated_at = now();

-- ---------------------------------------------------------------------------
-- Preferences / location / interests
-- ---------------------------------------------------------------------------
insert into public.profile_preferences (
    user_id, discover_genders, min_age, max_age, max_distance_km, intent
)
select d.id, '{}'::public.gender_identity[], 21, 45, 100, 'both'
from demo_seed_profiles d
on conflict (user_id) do update set
    discover_genders = excluded.discover_genders,
    min_age = excluded.min_age,
    max_age = excluded.max_age,
    max_distance_km = excluded.max_distance_km,
    intent = excluded.intent,
    updated_at = now();

insert into public.location_preferences (
    user_id, mode, manual_city, lat, lng, max_distance_km
)
select d.id, 'manual', d.city, d.last_lat, d.last_lng, 100
from demo_seed_profiles d
on conflict (user_id) do update set
    mode = 'manual',
    manual_city = excluded.manual_city,
    lat = excluded.lat,
    lng = excluded.lng,
    max_distance_km = excluded.max_distance_km,
    updated_at = now();

delete from public.user_interests
where user_id in (select id from demo_seed_profiles);

insert into public.user_interests (user_id, interest_id)
select d.id, i.id
from demo_seed_profiles d
cross join lateral unnest(d.interests) as slug(value)
join public.interests i on i.slug = slug.value
on conflict (user_id, interest_id) do nothing;

-- ---------------------------------------------------------------------------
-- Photos: two approved images per profile. The matching JPEGs are generated
-- by supabase/seed/generate_demo_images.ps1 and uploaded to:
--   makeout-media/<user-id>/photos/demo_<seq>_<n>.jpg
-- ---------------------------------------------------------------------------
delete from public.profile_photos
where user_id in (select id from demo_seed_profiles);

insert into public.profile_photos (
    id, user_id, storage_provider, object_key, variants, width, height,
    bytes, caption, position, is_primary, moderation_status
)
select
    ('d1000000-0000-4000-8000-' || lpad((d.seq * 10 + g.n)::text, 12, '0'))::uuid,
    d.id,
    'supabase',
    d.id::text || '/photos/demo_' || lpad(d.seq::text, 2, '0') || '_' || g.n || '.jpg',
    jsonb_build_object(
        'thumb', d.id::text || '/photos/demo_' || lpad(d.seq::text, 2, '0') || '_' || g.n || '.jpg',
        'card',  d.id::text || '/photos/demo_' || lpad(d.seq::text, 2, '0') || '_' || g.n || '.jpg',
        'full',  d.id::text || '/photos/demo_' || lpad(d.seq::text, 2, '0') || '_' || g.n || '.jpg'
    ),
    900,
    1200,
    180000,
    case when g.n = 1 then 'Demo photo' else null end,
    (g.n - 1)::smallint,
    g.n = 1,
    'approved'
from demo_seed_profiles d
cross join generate_series(1, 2) as g(n);

-- Refresh the denormalised count explicitly; the trigger already does this,
-- but the explicit update keeps the seed correct if triggers are disabled.
update public.profiles p
set photo_approved_count = (
    select count(*) from public.profile_photos ph
    where ph.user_id = p.id and ph.moderation_status = 'approved' and ph.deleted_at is null
)
where p.id in (select id from demo_seed_profiles);

-- Demo project switch. Ordinary production keeps the default (false).
update public.application_configuration
set value = 'true'::jsonb, updated_at = now()
where key = 'demo_profiles_enabled';

commit;
