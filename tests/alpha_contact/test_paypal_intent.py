from pathlib import Path
root = Path(__file__).resolve().parents[2]
ui = (root / 'src/org/qardiocore/lab/ProductUi.java').read_text(encoding='utf-8')
links = (root / 'src/org/qardiocore/lab/ProjectLinks.java').read_text(encoding='utf-8')
chooser = (root / 'src/org/qardiocore/lab/DonationChooser.java').read_text(encoding='utf-8')
support = ui[ui.index('private void support(){'):].split('\n', 1)[0]
home = ui[ui.index('private void home(){'):].split('\n', 1)[0]
assert 'https://paypal.me/stabblocks' in links
assert home.index('ConsumerCopy.SAFETY_SHORT',home.index('Add Qardio device')) < home.index('homeDonation(root)',home.index('Add Qardio device'))
assert 'spacing.topMargin=dp(40)' in ui and 'this::openDonation' in support
assert 'DonationChooser.show(' in ui and 'this::openExternal' in ui
assert 'ProjectLinks.PAYPAL' in chooser and 'Payments never unlock features' in support
assert 'Intent.ACTION_VIEW' in ui[ui.index('private void openExternal('):].split('\n',1)[0]
print('PASS support URL and shared voluntary donation flow source contract')
