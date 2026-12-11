-- New financial entries use vouchers governed by the accounting permissions.
delete from user_claim_denials where claim = 'finance.write';
delete from user_claims where claim = 'finance.write';
delete from role_claims where claim = 'finance.write';
delete from claims where name = 'finance.write';
