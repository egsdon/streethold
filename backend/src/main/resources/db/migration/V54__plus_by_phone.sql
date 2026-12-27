-- Plus can cost money on one kind of phone and be free on the other: whose store the phone someone used last has.
alter table user_account add column phone_store text;

-- One switch became two, both as it was.
insert into server_switch (name, is_on)
select v.name, s.is_on from server_switch s cross join (values ('PLUS_IPHONE'), ('PLUS_ANDROID')) v (name) where s.name = 'PLUS_REQUIRED';
delete from server_switch where name = 'PLUS_REQUIRED';
